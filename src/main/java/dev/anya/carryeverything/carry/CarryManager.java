package dev.anya.carryeverything.carry;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/** Authoritative forest of live entities. Calls are restricted to the logical server thread. */
public final class CarryManager {
    public static final String ALLOW_KEY = "carryeverything.allow";
    public static final String SHOULDERS_KEY = "carryeverything.shoulders";
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<MinecraftServer, CarryManager> INSTANCES = new WeakHashMap<>();
    private static final TagKey<net.minecraft.world.entity.EntityType<?>> DENIED = TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath("carryeverything", "denied_entities"));
    private static final TagKey<net.minecraft.world.entity.EntityType<?>> ALLOWED = TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath("carryeverything", "allowed_entities"));

    public record Rules(int maxCarried, int maxDepth, boolean shouldersEnabled, boolean mobCarrying,
                        boolean allowModdedEntities, double maxWidth, double maxHeight,
                        List<String> entityAllow, List<String> entityDeny, float popVolume) {
        public Rules {
            maxCarried = Math.max(1, Math.min(100, maxCarried));
            maxDepth = Math.max(1, Math.min(100, maxDepth));
            maxWidth = Math.max(0.1, Math.min(16, maxWidth));
            maxHeight = Math.max(0.1, Math.min(32, maxHeight));
            entityAllow = List.copyOf(entityAllow);
            entityDeny = List.copyOf(entityDeny);
            popVolume = Math.max(0, Math.min(0.2F, popVolume));
        }
        public static Rules defaults() {
            return new Rules(16, 16, true, false, false, 4, 8, List.of(),
                    List.of("minecraft:ender_dragon", "minecraft:wither"), 0.08F);
        }
    }

    public record TreeSnapshot(UUID rootId, List<UUID> nodes, List<CarryGraph.Edge> edges) {
        public TreeSnapshot { nodes = List.copyOf(nodes); edges = List.copyOf(edges); }
    }
    public record Metrics(int activeEdges, long lastTickNanos, long measuredTicks,
                          double meanTickMicros, double maxTickMicros) {}
    private record SafeRoot(Vec3 position, float yaw, float pitch) {}

    private final MinecraftServer server;
    private final CarryGraph graph = new CarryGraph();
    private final Map<UUID, LivingEntity> entities = new HashMap<>();
    private final Map<UUID, CarrySeatEntity> seats = new HashMap<>();
    private final Map<UUID, SafeRoot> safeRoots = new HashMap<>();
    private final Map<UUID, Long> lastPop = new HashMap<>();
    private final Set<UUID> mutations = new HashSet<>();
    private final Set<UUID> pendingDismount = new HashSet<>();
    private final Set<UUID> suspended = new HashSet<>();
    private Rules rules = Rules.defaults();
    private Predicate<LivingEntity> externalHandBlocked = ignored -> false;
    private BiFunction<LivingEntity, LivingEntity, CarryResult> externalAttachGuard = (carrier, rider) -> CarryResult.ok();
    private long tickNumber, lastTickNanos, measuredTicks, totalTickNanos, maxTickNanos;

    private CarryManager(MinecraftServer server) { this.server = server; }
    public static CarryManager get(MinecraftServer server) {
        return INSTANCES.computeIfAbsent(server, CarryManager::new);
    }
    public static void forget(MinecraftServer server) { INSTANCES.remove(server); }
    public void configure(Rules rules) { this.rules = rules; }
    public Rules rules() { return rules; }
    public void setExternalHandBlocked(Predicate<LivingEntity> predicate) { externalHandBlocked = predicate; }
    public void setExternalAttachGuard(BiFunction<LivingEntity, LivingEntity, CarryResult> guard) { externalAttachGuard = guard; }
    public boolean isCarried(Entity entity) { return graph.isCarried(entity.getUUID()); }
    public boolean hasChildren(Entity entity) { return graph.hasChildren(entity.getUUID()); }
    public int totalEdges() { return graph.edgeCount(); }
    public UUID carrierOf(Entity entity) {
        CarryGraph.Edge edge = graph.parent(entity.getUUID());
        return edge == null ? null : edge.carrier();
    }
    public SeatSlot slotOf(Entity entity) {
        CarryGraph.Edge edge = graph.parent(entity.getUUID());
        return edge == null ? null : edge.slot();
    }
    public List<UUID> childrenOf(Entity entity) { return graph.children(entity.getUUID()); }
    public UUID childInSlot(Entity entity, SeatSlot slot) {
        for (UUID rider : graph.children(entity.getUUID())) if (graph.parent(rider).slot() == slot) return rider;
        return null;
    }
    public LivingEntity entity(UUID uuid) {
        LivingEntity cached = entities.get(uuid);
        if (cached != null && !cached.isRemoved()) return cached;
        for (ServerLevel level : server.getAllLevels()) {
            Entity found = level.getEntity(uuid);
            if (found instanceof LivingEntity living) return living;
        }
        return null;
    }
    public Metrics metrics() {
        return new Metrics(graph.edgeCount(), lastTickNanos, measuredTicks,
                measuredTicks == 0 ? 0 : (totalTickNanos / (double) measuredTicks) / 1000.0,
                maxTickNanos / 1000.0);
    }
    public void resetMetrics() { lastTickNanos = measuredTicks = totalTickNanos = maxTickNanos = 0; }

    public CarryResult canAttach(ServerPlayer actor, LivingEntity carrier, LivingEntity rider, SeatSlot slot) {
        if (!actor.equals(carrier)) return CarryResult.deny("You can only attach riders to yourself.");
        if (actor.isSpectator()) return CarryResult.deny("Spectators cannot carry.");
        double reach = actor.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE);
        Vec3 eye = actor.getEyePosition();
        var box = rider.getBoundingBox();
        Vec3 closest = new Vec3(Math.max(box.minX, Math.min(box.maxX, eye.x)),
                Math.max(box.minY, Math.min(box.maxY, eye.y)), Math.max(box.minZ, Math.min(box.maxZ, eye.z)));
        if (eye.distanceToSqr(closest) > reach * reach) return CarryResult.deny("That entity is out of reach.");
        if (!actor.hasLineOfSight(rider)) return CarryResult.deny("That entity is behind an obstruction.");
        if (rider instanceof OwnableEntity owned && owned.getOwnerUUID() != null
                && !owned.getOwnerUUID().equals(actor.getUUID())) return CarryResult.deny("That entity belongs to another player.");
        return canAttachInternal(carrier, rider, slot, false);
    }

    public CarryResult tryAttach(ServerPlayer actor, LivingEntity carrier, LivingEntity rider, SeatSlot slot) {
        CarryResult permission = canAttach(actor, carrier, rider, slot);
        return permission.success() ? attach(carrier, rider, slot) : permission;
    }

    public CarryResult tryAttachMob(LivingEntity carrier, LivingEntity rider, SeatSlot slot) {
        if (!rules.mobCarrying()) return CarryResult.deny("Mob carrying is disabled.");
        if (carrier instanceof Player || rider instanceof Player)
            return CarryResult.deny("Autonomous mobs cannot pick up players.");
        if (rider instanceof OwnableEntity owned && owned.getOwnerUUID() != null)
            return CarryResult.deny("Autonomous mobs cannot pick up owned entities.");
        if (carrier instanceof OwnableEntity owned && owned.getOwnerUUID() != null)
            return CarryResult.deny("Autonomous carrying does not change an owned pet's passengers.");
        if (!(carrier.level() instanceof ServerLevel level)
                || !net.neoforged.neoforge.event.EventHooks.canEntityGrief(level, carrier))
            return CarryResult.deny("Mob interaction protections deny carrying here.");
        if (carrier.distanceToSqr(rider) > 9) return CarryResult.deny("Target is too far away.");
        CarryResult permission = canAttachInternal(carrier, rider, slot, true);
        return permission.success() ? attach(carrier, rider, slot) : permission;
    }

    private CarryResult canAttachInternal(LivingEntity carrier, LivingEntity rider, SeatSlot slot, boolean mob) {
        if (!(carrier.level() instanceof ServerLevel) || carrier.level() != rider.level())
            return CarryResult.deny("Carrier and rider must be in the same server dimension.");
        if (suspended.contains(carrier.getUUID()) || suspended.contains(rider.getUUID()))
            return CarryResult.deny("The carry tree is changing dimension.");
        CarryResult carrierEligibility = eligible(carrier);
        if (!carrierEligibility.success()) return carrierEligibility;
        CarryResult riderEligibility = eligible(rider);
        if (!riderEligibility.success()) return riderEligibility;
        if (rider instanceof Player player && !player.getPersistentData().getBoolean(ALLOW_KEY))
            return CarryResult.deny("That player has not enabled carrying with /carry allow on.");
        if (rider.isPassenger() || rider.isVehicle()) return CarryResult.deny("That entity already has a vehicle or passengers.");
        if (carrier.isVehicle() || (carrier.isPassenger() && !(carrier.getVehicle() instanceof CarrySeatEntity)))
            return CarryResult.deny("Leave the other vehicle first.");
        if (slot.isShoulder() && (!rules.shouldersEnabled()
                || carrier instanceof Player p && !p.getPersistentData().getBoolean(SHOULDERS_KEY)))
            return CarryResult.deny("Shoulder seats are disabled. Use /carry shoulders on.");
        if (slot == SeatSlot.HAND && (externalHandBlocked.test(carrier)
                || (!freeHand(carrier.getMainHandItem()) && !freeHand(carrier.getOffhandItem()))))
            return CarryResult.deny("A free hand is required to hold an entity.");
        return graph.mayAttach(carrier.getUUID(), rider.getUUID(), slot, rules.maxCarried(), rules.maxDepth());
    }

    public CarryResult eligible(LivingEntity entity) {
        if (!entity.isAlive() || entity.isRemoved() || entity.isSleeping() || entity.isSpectator())
            return CarryResult.deny("That entity is unavailable.");
        if (entity.isMultipartEntity() || entity.getType() == EntityType.ENDER_DRAGON || entity.getType() == EntityType.WITHER
                || entity.getBbWidth() > rules.maxWidth() || entity.getBbHeight() > rules.maxHeight())
            return CarryResult.deny("That entity has unsupported multipart or oversized geometry.");
        if (entity.getType().is(DENIED) || matches(entity, rules.entityDeny()))
            return CarryResult.deny("That entity is excluded by server rules.");
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        if (!id.getNamespace().equals("minecraft") && !rules.allowModdedEntities()
                && !entity.getType().is(ALLOWED) && !matches(entity, rules.entityAllow()))
            return CarryResult.deny("That modded entity needs an explicit server allow rule.");
        return CarryResult.ok();
    }

    private static boolean freeHand(ItemStack stack) {
        if (stack.isEmpty()) return true;
        ResourceLocation item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return item.getNamespace().equals("carryeverything") && item.getPath().equals("carry_glove");
    }

    private static boolean matches(LivingEntity entity, List<String> patterns) {
        String id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
        for (String pattern : patterns) {
            if (pattern.startsWith("#")) {
                ResourceLocation tag = ResourceLocation.tryParse(pattern.substring(1));
                if (tag != null && entity.getType().is(TagKey.create(Registries.ENTITY_TYPE, tag))) return true;
            } else if (pattern.equals(id) || pattern.equals("*")
                    || pattern.endsWith(":*") && id.startsWith(pattern.substring(0, pattern.length() - 1))) return true;
        }
        return false;
    }

    private CarryResult attach(LivingEntity carrier, LivingEntity rider, SeatSlot slot) {
        CarryResult extraPolicy = externalAttachGuard.apply(carrier, rider);
        if (!extraPolicy.success()) return extraPolicy;
        ServerLevel level = (ServerLevel) carrier.level();
        Vec3 desired = seatPosition(carrier, rider, slot, carrier.position());
        if (!SafeGround.clearSweep(level, rider, rider.position(), desired)) return CarryResult.deny("There is not enough safe clearance for that seat.");
        Optional<Vec3> recovery = SafeGround.find(level, rider, rider.position(), 8, 12);
        if (recovery.isEmpty()) return CarryResult.deny("No safe nearby ground is available for dismounting.");
        // Check the whole merging subtree before changing any existing state.
        Map<UUID, Vec3> positions = plannedSubtree(rider, desired);
        for (var entry : positions.entrySet()) {
            LivingEntity member = entry.getKey().equals(rider.getUUID()) ? rider : entity(entry.getKey());
            if (member == null || !SafeGround.clearSweep(level, member, member.position(), entry.getValue()))
                return CarryResult.deny("The attached carry tree would not fit safely.");
        }
        CarrySeatEntity seat = CarryEntities.SEAT.get().create(level);
        if (seat == null) return CarryResult.deny("The seat could not be created.");
        seat.initialize(carrier, slot, desired);
        SafeGround.remember(rider, level, recovery.get());
        if (!level.addFreshEntity(seat)) {
            rider.getPersistentData().remove(SafeGround.RECOVERY_KEY);
            return CarryResult.deny("The world refused the seat.");
        }
        mutations.add(rider.getUUID());
        boolean mounted;
        try { mounted = rider.startRiding(seat, true); }
        finally { mutations.remove(rider.getUUID()); }
        if (!mounted || rider.getVehicle() != seat) {
            seat.discard();
            rider.getPersistentData().remove(SafeGround.RECOVERY_KEY);
            return CarryResult.deny("A protection or riding rule refused the pickup.");
        }
        CarryResult connected = graph.attach(carrier.getUUID(), rider.getUUID(), slot, rules.maxCarried(), rules.maxDepth());
        if (!connected.success()) {
            rider.stopRiding(); seat.discard(); SafeGround.ground(rider, recovery.get());
            return connected;
        }
        entities.put(carrier.getUUID(), carrier); entities.put(rider.getUUID(), rider);
        seats.put(rider.getUUID(), seat);
        seat.positionPassengerNow(rider);
        LivingEntity root = entity(graph.root(carrier.getUUID()));
        if (root != null) safeRoots.put(root.getUUID(), new SafeRoot(root.position(), root.getYRot(), root.getXRot()));
        updateRecovery(carrier, rider);
        return CarryResult.ok();
    }

    /** Feet position derives from live dimensions and the rider's scaled seat attachment. */
    public static Vec3 seatPosition(LivingEntity carrier, LivingEntity rider, SeatSlot slot, Vec3 origin) {
        return seatPosition(carrier, rider, slot, origin, carrier.getYRot());
    }

    /** Also used by portal preflight, which knows the destination carrier yaw in advance. */
    public static Vec3 seatPosition(LivingEntity carrier, LivingEntity rider, SeatSlot slot, Vec3 origin, float carrierYaw) {
        double yaw = Math.toRadians(carrierYaw);
        double rightX = Math.cos(yaw), rightZ = Math.sin(yaw);
        double forwardX = -Math.sin(yaw), forwardZ = Math.cos(yaw);
        Vec3 anchor = switch (slot) {
            case HEAD -> origin.add(0, carrier.getBbHeight() + 0.04, 0);
            case LEFT_SHOULDER, RIGHT_SHOULDER -> {
                double side = (carrier.getBbWidth() + rider.getBbWidth()) * 0.5 + 0.08;
                if (slot == SeatSlot.LEFT_SHOULDER) side = -side;
                yield origin.add(rightX * side, carrier.getBbHeight() * 0.63, rightZ * side);
            }
            case HAND -> {
                double forward = (carrier.getBbWidth() + rider.getBbWidth()) * 0.5 + 0.20;
                yield origin.add(forwardX * forward, Math.max(0.08, carrier.getBbHeight() * 0.30 - rider.getBbHeight() * 0.20), forwardZ * forward);
            }
        };
        // Vanilla's Entity.positionRider subtracts the passenger's VEHICLE
        // attachment. Doing it here keeps the planned feet/AABB, collision sweep
        // and actual anchor identical instead of moving only the rendered model.
        // A hand-held body does not use the sitting model and keeps its feet rule.
        return slot == SeatSlot.HAND ? anchor : anchor.subtract(
                rider.getAttachments().get(EntityAttachment.VEHICLE, 0, rider.getYRot()));
    }

    private Map<UUID, Vec3> plannedSubtree(LivingEntity root, Vec3 rootPosition) {
        Map<UUID, Vec3> desired = new LinkedHashMap<>();
        desired.put(root.getUUID(), rootPosition);
        for (CarryGraph.Edge edge : graph.subtreeEdges(root.getUUID())) {
            LivingEntity carrier = entity(edge.carrier()), rider = entity(edge.rider());
            if (carrier == null || rider == null || !desired.containsKey(edge.carrier())) continue;
            desired.put(edge.rider(), seatPosition(carrier, rider, edge.slot(), desired.get(edge.carrier())));
        }
        return desired;
    }

    public void tick() {
        long begin = System.nanoTime();
        tickNumber++;
        for (UUID id : List.copyOf(pendingDismount)) {
            pendingDismount.remove(id);
            LivingEntity rider = entity(id);
            // A later protection listener may have cancelled vanilla's dismount.
            // Only finish cleanup after the rider actually left this seat.
            if (rider != null && rider.getVehicle() != seats.get(id)) detachAffected(rider, true);
        }
        for (CarryGraph.Edge edge : List.copyOf(graph.edges())) {
            LivingEntity carrier = entity(edge.carrier()), rider = entity(edge.rider());
            CarrySeatEntity seat = seats.get(edge.rider());
            if (rider == null || carrier == null || !carrier.isAlive() || !rider.isAlive()
                    || carrier.level() != rider.level() || seat == null || seat.isRemoved()
                    || rider.getVehicle() != seat || rider instanceof Player riderPlayer && !riderPlayer.getPersistentData().getBoolean(ALLOW_KEY)
                    || carrier != null && edge.slot() == SeatSlot.HAND && (externalHandBlocked.test(carrier)
                        || !freeHand(carrier.getMainHandItem()) && !freeHand(carrier.getOffhandItem()))
                    || carrier instanceof Player carrierPlayer && edge.slot().isShoulder()
                        && (!rules.shouldersEnabled() || !carrierPlayer.getPersistentData().getBoolean(SHOULDERS_KEY))) {
                if (rider != null) detachAffected(rider, false); else removeMissing(edge.rider());
            }
        }
        for (UUID rootId : List.copyOf(graph.roots())) {
            LivingEntity root = entity(rootId);
            if (root == null || !(root.level() instanceof ServerLevel level)) continue;
            SafeRoot lastRoot = safeRoots.get(rootId);
            if (lastRoot != null && lastRoot.position().distanceToSqr(root.position()) > 256) {
                // A command/other mod teleported the root without the portal transaction.
                // Riders stay in their original dimension and receive safe grounding.
                dropChildren(root, true);
                continue;
            }
            Map<UUID, Vec3> positions = plannedSubtree(root, root.position());
            boolean fits = true;
            for (var entry : positions.entrySet()) {
                if (entry.getKey().equals(rootId)) continue;
                LivingEntity rider = entity(entry.getKey());
                CarrySeatEntity seat = seats.get(entry.getKey());
                if (rider == null || seat == null || !SafeGround.clearSweep(level, rider, seat.position(), entry.getValue())) { fits = false; break; }
            }
            if (!fits) {
                SafeRoot previous = safeRoots.get(rootId);
                if (previous != null && SafeGround.clear(level, root, previous.position())) {
                    SafeGround.correctPosition(root, previous.position(), previous.yaw(), previous.pitch());
                    positions = plannedSubtree(root, previous.position());
                    boolean oldFits = true;
                    for (var entry : positions.entrySet()) {
                        LivingEntity member = entity(entry.getKey());
                        if (member == null || !SafeGround.clear(level, member, entry.getValue())) { oldFits = false; break; }
                    }
                    if (!oldFits) { dropChildren(root, true); continue; }
                } else { dropChildren(root, true); continue; }
            } else safeRoots.put(rootId, new SafeRoot(root.position(), root.getYRot(), root.getXRot()));
            for (var entry : positions.entrySet()) {
                CarrySeatEntity seat = seats.get(entry.getKey());
                LivingEntity rider = entity(entry.getKey());
                if (seat != null && rider != null) {
                    seat.setPos(entry.getValue());
                    seat.positionPassengerNow(rider);
                    rider.setDeltaMovement(Vec3.ZERO);
                    rider.fallDistance = 0;
                    if (tickNumber % 20 == 0) updateRecovery(root, rider);
                }
            }
        }
        safeRoots.keySet().retainAll(graph.roots());
        if (tickNumber % 200 == 0) {
            lastPop.entrySet().removeIf(e -> tickNumber - e.getValue() > 200);
            entities.keySet().removeIf(id -> !graph.hasChildren(id) && !graph.isCarried(id) && !suspended.contains(id));
        }
        lastTickNanos = System.nanoTime() - begin;
        measuredTicks++; totalTickNanos += lastTickNanos; maxTickNanos = Math.max(maxTickNanos, lastTickNanos);
    }

    private void updateRecovery(LivingEntity near, LivingEntity rider) {
        if (!(rider.level() instanceof ServerLevel level)) return;
        SafeGround.find(level, rider, near.position(), 3, 4).ifPresent(p -> SafeGround.remember(rider, level, p));
    }

    /** Called by the dismount event; mutation is delayed until the vanilla event has finished. */
    public void onDismount(Entity rider) {
        if (!mutations.contains(rider.getUUID()) && !suspended.contains(rider.getUUID()) && graph.isCarried(rider.getUUID()))
            pendingDismount.add(rider.getUUID());
    }

    public void detach(Entity rider, boolean pop) { detachAffected(rider, pop); }
    public void detachAffected(Entity member, boolean pop) { detachIds(graph.subtree(member.getUUID()), member, pop); }
    public void dropChildren(Entity carrier, boolean pop) {
        List<UUID> children = new ArrayList<>(graph.subtree(carrier.getUUID()));
        children.remove(carrier.getUUID());
        detachIds(children, carrier, pop);
    }

    private void detachIds(List<UUID> ids, Entity source, boolean pop) {
        List<UUID> reversed = new ArrayList<>(ids); Collections.reverse(reversed);
        boolean changed = false;
        for (UUID id : reversed) {
            CarryGraph.Edge edge = graph.detach(id);
            CarrySeatEntity seat = seats.remove(id);
            if (edge == null && seat == null) continue;
            changed = true;
            LivingEntity rider = entity(id);
            if (rider == null) { if (seat != null) seat.beginRecovery(); continue; }
            ServerLevel level = (ServerLevel) rider.level();
            Optional<Vec3> safe = SafeGround.recoveryLocation(level, rider, source.level() == rider.level() ? source.position() : rider.position());
            if (safe.isEmpty()) {
                if (seat != null) seat.beginRecovery();
                LOGGER.warn("Carry Everything preserved rider {} on a recovery seat: no safe ground in {}", id, level.dimension().location());
                continue;
            }
            mutations.add(id);
            try { rider.stopRiding(); } finally { mutations.remove(id); }
            if (rider.isPassenger()) {
                // Respect a third-party dismount cancellation instead of deleting its vehicle.
                if (seat != null) seat.beginRecovery();
                LOGGER.warn("A riding protection delayed safe detach for {}", id);
                continue;
            }
            SafeGround.move(rider, safe.get());
            rider.getPersistentData().remove(SafeGround.RECOVERY_KEY);
            if (seat != null) seat.discard();
        }
        if (pop && changed) quietPop(source);
    }

    private void removeMissing(UUID rider) {
        for (UUID child : new ArrayList<>(graph.children(rider))) {
            LivingEntity entity = entity(child);
            if (entity != null) detachAffected(entity, false); else removeMissing(child);
        }
        graph.detach(rider);
        CarrySeatEntity seat = seats.remove(rider);
        if (seat != null) seat.beginRecovery();
    }

    private void quietPop(Entity entity) {
        long previous = lastPop.getOrDefault(entity.getUUID(), -100L);
        if (rules.popVolume() <= 0 || tickNumber - previous < 20) return;
        lastPop.put(entity.getUUID(), tickNumber);
        entity.level().playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, SoundSource.PLAYERS, rules.popVolume(), 1.15F);
    }

    public TreeSnapshot snapshot(Entity member) {
        UUID root = graph.root(member.getUUID());
        return new TreeSnapshot(root, graph.subtree(root), graph.subtreeEdges(root));
    }

    /** Remove only vehicle links for an already preflighted portal transaction. Recovery data survives. */
    public TreeSnapshot suspendTree(Entity member) {
        TreeSnapshot snapshot = snapshot(member);
        suspended.addAll(snapshot.nodes());
        List<UUID> unmounted = new ArrayList<>();
        try {
            // Keep every old seat and graph edge until all riders have actually dismounted.
            // If a protection vetoes one rider, previously released riders can be remounted.
            for (CarryGraph.Edge edge : snapshot.edges()) {
                LivingEntity rider = entity(edge.rider());
                if (rider == null) throw new IllegalStateException("A carry member disappeared during portal preparation");
                mutations.add(rider.getUUID());
                try { rider.stopRiding(); } finally { mutations.remove(rider.getUUID()); }
                if (rider.isPassenger()) throw new IllegalStateException("Dismount protection refused portal preparation for " + rider.getUUID());
                unmounted.add(rider.getUUID());
            }
        } catch (RuntimeException error) {
            for (UUID id : unmounted) {
                LivingEntity rider = entity(id);
                CarrySeatEntity seat = seats.get(id);
                if (rider != null && seat != null) {
                    mutations.add(id);
                    boolean restored;
                    try { restored = rider.startRiding(seat, true); }
                    catch (RuntimeException failure) {
                        LOGGER.warn("A mod prevented restoration of a cancelled carry transfer for {}", id, failure);
                        restored = false;
                    }
                    finally { mutations.remove(id); }
                    if (!restored) detachAffected(rider, false);
                }
            }
            suspended.removeAll(snapshot.nodes());
            throw error;
        }
        for (CarryGraph.Edge edge : snapshot.edges()) {
            CarrySeatEntity seat = seats.remove(edge.rider());
            graph.detach(edge.rider());
            if (seat != null) seat.discard();
        }
        return snapshot;
    }

    /** The caller supplies exact post-transfer entities, including new instances returned for mobs. */
    public CarryResult restoreTree(TreeSnapshot snapshot, Map<UUID, LivingEntity> moved) {
        for (UUID id : snapshot.nodes()) {
            LivingEntity member = moved.get(id);
            if (member == null || !member.isAlive()) return abortRestore(snapshot, moved, "A transferred rider is missing.");
            entities.put(id, member);
        }
        suspended.removeAll(snapshot.nodes());
        for (CarryGraph.Edge edge : snapshot.edges()) {
            LivingEntity carrier = moved.get(edge.carrier()), rider = moved.get(edge.rider());
            if (carrier.level() != rider.level()) return abortRestore(snapshot, moved, "The transfer did not reach one dimension.");
            CarryResult result = attach(carrier, rider, edge.slot());
            if (!result.success()) return abortRestore(snapshot, moved, result.message());
        }
        return CarryResult.ok();
    }

    private CarryResult abortRestore(TreeSnapshot snapshot, Map<UUID, LivingEntity> moved, String message) {
        suspended.removeAll(snapshot.nodes());
        for (LivingEntity member : moved.values()) {
            detachAffected(member, false);
            recover(member);
        }
        return CarryResult.deny(message);
    }

    public void endSuspension(TreeSnapshot snapshot) { suspended.removeAll(snapshot.nodes()); }

    public void recover(Entity entity) {
        if (!(entity.level() instanceof ServerLevel) || suspended.contains(entity.getUUID()) || graph.isCarried(entity.getUUID())) return;
        if (!entity.getPersistentData().contains(SafeGround.RECOVERY_KEY, 10)) return;
        if (entity.getVehicle() instanceof CarrySeatEntity seat) { recoverSeat(seat); return; }
        if (!entity.isPassenger() && !SafeGround.ground(entity, entity.position()))
            LOGGER.warn("Carry Everything recovery is pending for {}: no safe ground is available", entity.getUUID());
    }

    public void recoverSeat(CarrySeatEntity seat) {
        if (!(seat.level() instanceof ServerLevel level)) return;
        if (seat.tickCount % 20 != 1 && seat.tickCount > 1) return;
        for (Entity rider : List.copyOf(seat.getPassengers())) {
            Optional<Vec3> target = SafeGround.recoveryLocation(level, rider, seat.position());
            if (target.isEmpty()) continue;
            mutations.add(rider.getUUID());
            try { rider.stopRiding(); } finally { mutations.remove(rider.getUUID()); }
            if (!rider.isPassenger()) {
                SafeGround.move(rider, target.get());
                rider.getPersistentData().remove(SafeGround.RECOVERY_KEY);
            }
        }
        if (seat.getPassengers().isEmpty()) seat.discard();
    }
}
