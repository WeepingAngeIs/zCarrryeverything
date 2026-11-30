package dev.anya.carryeverything.house;

import dev.anya.carryeverything.CarryConfig;
import dev.anya.carryeverything.CarryEverything;
import dev.anya.carryeverything.CarryInteractions;
import dev.anya.carryeverything.block.AssemblyCustodyService;
import dev.anya.carryeverything.block.AssemblyCustodyService.AssemblyBridge;
import dev.anya.carryeverything.block.AssemblyCustodyService.BodyView;
import dev.anya.carryeverything.block.AssemblyCustodyService.CandidateView;
import dev.anya.carryeverything.block.BlockCarryService;
import dev.anya.carryeverything.block.BlockProtection;
import dev.anya.carryeverything.block.CarryBlockPermissionEvent.Operation;
import dev.anya.carryeverything.block.ClaimProtection;
import dev.anya.carryeverything.carry.CarryManager;
import dev.anya.carryeverything.carry.SafeGround;
import dev.anya.carryeverything.compat.CarryOnCompat;
import dev.anya.carryeverything.house.network.HouseNetwork;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Bridges authoritative custody and a state-only moving collision floor. There is
 * no inventory payload in an entity, packet, command argument or client cache.
 */
public final class HouseController implements AssemblyBridge {
    public static final String RECOVERY_KEY = "carryeverything.house_recovery";
    private static final Map<MinecraftServer, HouseController> INSTANCES = new WeakHashMap<>();
    private final MinecraftServer server;
    private final Map<UUID, HouseBodyEntity> bodies = new HashMap<>();
    private final Map<UUID, Binding> bindings = new HashMap<>();
    private final Map<UUID, Capture> captures = new HashMap<>();
    private final Map<UUID, Placement> placements = new HashMap<>();
    private final Map<UUID, Integer> feedbackAt = new HashMap<>();
    private final Set<HouseBodyEntity> pendingRetirement = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<PendingLoad> pendingLoads = new ArrayList<>();
    private final Set<HouseBodyEntity> pendingNativeLoads = Collections.newSetFromMap(new WeakHashMap<>());
    private long measuredTicks,totalTickNanos,maxTickNanos;

    private record Capture(UUID owner, CandidateView candidate, List<Vec3> route,
                           Map<UUID, Vec3> recovery, Vec3 carrier) { }
    private record Placement(Vec3 from, Vec3 to, List<HouseTransport.OccupantMove> occupants) { }
    private record PendingLoad(HouseBodyEntity body, BooleanSupplier canceled) { }
    private static final class Binding {
        final UUID owner, token;
        final List<Vec3> route;
        final int started;
        Vec3 lastCarrier;
        float yaw, pitch;
        int stage;
        int waitingSince=-1;
        Binding(ServerPlayer player, UUID token, List<Vec3> route) {
            this.owner = player.getUUID(); this.token = token; this.route = List.copyOf(route);
            this.started = player.server.getTickCount(); remember(player);
        }
        void remember(ServerPlayer player) { lastCarrier = player.position(); yaw = player.getYRot(); pitch = player.getXRot(); }
    }

    private HouseController(MinecraftServer server) { this.server = server; }
    public static HouseController get(MinecraftServer server) { return INSTANCES.computeIfAbsent(server, HouseController::new); }
    public static Optional<HouseBodyEntity> body(MinecraftServer server, UUID token) {
        HouseBodyEntity body = get(server).bodies.get(token);
        return body == null || body.isRemoved() ? Optional.empty() : Optional.of(body);
    }
    public static String status(ServerPlayer player) {
        var custody = AssemblyCustodyService.status(player);
        if (custody.isEmpty()) return AssemblyCustodyService.hasCustody(player)
                ? "House work or custody reconciliation is pending; use /carry house cancel or recover."
                : "No house is in your custody.";
        var v = custody.get(); var physical = body(player.server, v.token());
        return "House " + v.token() + ": " + v.phase() + ", " + v.blockCount() + " blocks, "
                + v.dimension().location() + ", floor " + (physical.isEmpty() ? "not loaded" : physical.get().frozen() ? "parked" : "moving")
                + "; source " + v.sourceOrigin().toShortString()
                + v.destinationOrigin().map(p->"; destination "+p.toShortString()).orElse("")
                + (v.containsSpawner() ? "; Creative-only spawner custody" : "")
                + (v.recoveryReason().isBlank() ? "" : "; " + v.recoveryReason());
    }

    public static Vec3 overhead(ServerPlayer player, BlockPos size) {
        return new Vec3(player.getX()-size.getX()/2.0, player.getY()+player.getBbHeight()+0.75, player.getZ()-size.getZ()/2.0);
    }
    private static List<Vec3> liftRoute(Vec3 source, Vec3 target, BlockPos size) {
        double high = Math.max(source.y+size.getY()+1.0, target.y);
        List<Vec3> route = new ArrayList<>();
        Vec3 previous = source;
        for (Vec3 p : List.of(new Vec3(source.x, high, source.z), new Vec3(target.x, high, target.z), target)) {
            if (previous.distanceToSqr(p) > 1.0E-12) route.add(p);
            previous = p;
        }
        return List.copyOf(route);
    }

    @Override public String carrierDenial(ServerPlayer actor) {
        if (!actor.isAlive() || actor.isSpectator() || actor.isSleeping() || !actor.getAbilities().mayBuild)
            return "Your current state cannot carry a house.";
        if (!HouseNetwork.capable(actor)) return "This client has not acknowledged the moving-house protocol.";
        var manager = CarryManager.get(server);
        if (actor.isPassenger() || manager.isCarried(actor) || manager.hasChildren(actor))
            return "The small house prototype requires an unseated carrier with no carry-tree riders.";
        if (BlockCarryService.hasBlock(actor)) return "Place your single carried block before carrying a house.";
        return CarryOnCompat.denial(actor, actor);
    }
    private boolean participant(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.isPassenger()
                && player.getPersistentData().getBoolean(CarryManager.ALLOW_KEY)
                && HouseNetwork.capable(player) && !AssemblyCustodyService.hasCustody(player)
                && !BlockCarryService.hasBlock(player)
                && !CarryManager.get(server).hasChildren(player)
                && CarryOnCompat.denial(player, player) == null;
    }

    @Override public String captureDenial(ServerPlayer actor, CandidateView candidate, Vec3 requested) {
        String denial = carrierDenial(actor);
        if (denial != null) return denial;
        if (!actor.level().dimension().equals(candidate.dimension())) return "The candidate is in another dimension.";
        if (requested.distanceToSqr(overhead(actor, candidate.size())) > 1.0E-8)
            return "The requested house position is not above this carrier.";
        Vec3 source = Vec3.atLowerCornerOf(candidate.sourceOrigin());
        AABB originalHull = hull(source, candidate.size());
        if (originalHull.intersects(actor.getBoundingBox())) return "Stand outside the selected house while lifting it.";
        HouseBodyEntity preview = new HouseBodyEntity(HouseEntities.BODY.get(), actor.level());
        preview.initialize(new BodyView(candidate.candidateId(), actor.getUUID(), candidate.dimension(), source,
                candidate.size(), candidate.containsSpawner(), candidate.cells()));
        List<Vec3> route = liftRoute(source, requested, candidate.size());
        Set<BlockPos> sourceCells = new HashSet<>();
        for (var cell : candidate.cells()) sourceCells.add(candidate.sourceOrigin().offset(cell.offset()));
        var plan = HouseTransport.planCaptureRoute(preview, route, this::participant, sourceCells);
        if (!plan.accepted()) { HouseTransport.removed(preview); return plan.denial(); }
        Map<UUID, Vec3> fallback = new HashMap<>();
        for (var occupant : plan.occupants()) {
            ServerPlayer player = server.getPlayerList().getPlayer(occupant.player());
            if (player == null) { HouseTransport.removed(preview); return "An occupant disconnected during preview."; }
            Optional<Vec3> ground = groundOutside(player, originalHull, player.position());
            if (ground.isEmpty()) { HouseTransport.removed(preview); return "No authorized real ground outside the candidate is available for occupant recovery."; }
            fallback.put(player.getUUID(), ground.get());
        }
        Vec3 previous = source;
        for (Vec3 waypoint : route) {
            denial = routePermissions(actor, candidate.cells(), previous, waypoint, plan.occupants(), source);
            if (denial != null) { HouseTransport.removed(preview); return denial; }
            previous = waypoint;
        }
        HouseTransport.removed(preview);
        captures.put(candidate.candidateId(), new Capture(actor.getUUID(), candidate, route, Map.copyOf(fallback), actor.position()));
        return null;
    }

    @Override public void publish(BodyView view) {
        ServerLevel level = server.getLevel(view.dimension());
        ServerPlayer actor = server.getPlayerList().getPlayer(view.owner());
        if (level == null || actor == null || actor.level() != level) throw new IllegalStateException("House owner or dimension is unavailable");
        HouseBodyEntity body = bodies.get(view.token());
        if (body != null && !body.isRemoved()) {
            if (!sameView(body, view)) throw new IllegalStateException("Loaded house view disagrees with custody");
            if (body.position().distanceToSqr(view.origin()) > 1.0E-8 && !groundOccupants(body, true))
                throw new IllegalStateException("An older floor still supports an occupant");
            HouseTransport.releaseOccupants(body);
            body.initialize(view);
        } else {
            body = new HouseBodyEntity(HouseEntities.BODY.get(), level);
            body.initialize(view);
            if (!level.addFreshEntity(body)) {
                HouseTransport.removed(body);
                throw new IllegalStateException("The protected house floor could not be created");
            }
            bodies.put(view.token(), body);
        }
        Capture capture = captures.remove(view.token());
        List<Vec3> route;
        if (capture != null) {
            route = capture.route();
            for (var entry : capture.recovery().entrySet()) {
                ServerPlayer occupant = server.getPlayerList().getPlayer(entry.getKey());
                if (occupant != null) rememberRecovery(occupant, view.token(), entry.getValue());
            }
        } else {
            // Recovery is explicit. Rebinding does not claim a saved client pose is safe.
            route = liftRoute(body.position(), overhead(actor, view.size()), view.size());
            for (ServerPlayer occupant : HouseTransport.occupants(body)) {
                Optional<Vec3> ground = groundOutside(occupant, body.getBoundingBox(), occupant.position());
                if (ground.isEmpty()) throw new IllegalStateException("Recovery needs safe real ground for every occupant");
                rememberRecovery(occupant, body.token(), ground.get());
            }
        }
        String denial = HouseTransport.prepareOccupants(body, this::participant);
        if (denial != null) { HouseTransport.freeze(body, denial); throw new IllegalStateException(denial); }
        bindings.put(view.token(), new Binding(actor, view.token(), route));
        HouseSelection.clear(actor);
    }

    @Override public void beforeSourceMutation(MinecraftServer ignored,UUID token) {
        Capture capture=captures.get(token);
        if(capture==null)throw new IllegalStateException("The verified occupant recovery plan is missing");
        for(var entry:capture.recovery().entrySet()){
            ServerPlayer player=server.getPlayerList().getPlayer(entry.getKey());
            if(player==null)throw new IllegalStateException("An occupant disconnected before capture");
            rememberRecovery(player,token,entry.getValue());
        }
        server.getPlayerList().saveAll();
    }

    @Override public String placementDenial(ServerPlayer actor, BodyView view, BlockPos destination) {
        Vec3 target = Vec3.atLowerCornerOf(destination);
        double reach = actor.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE);
        if (!actor.canInteractWithBlock(destination, 0)) return "Choose a placement origin within your normal block reach.";
        double dx = target.x-view.origin().x, dz = target.z-view.origin().z;
        if (dx*dx+dz*dz > reach*reach || Math.abs(target.y-view.origin().y) > 8)
            return "The real-block placement must be close to the carried house.";
        HouseBodyEntity body = bodies.get(view.token());
        boolean partial=AssemblyCustodyService.status(actor).map(s->s.phase()==AssemblyCustodyService.AssemblyPhase.PLACING).orElse(false);
        Set<UUID> arriving=new HashSet<>();
        if(!partial&&body!=null&&!body.isRemoved())for(ServerPlayer p:HouseTransport.occupants(body))arriving.add(p.getUUID());
        for(Entity entity:actor.level().getEntities((Entity)null,hull(target,view.size()).deflate(0.002),Entity::isAlive)){
            if(entity instanceof HouseBodyEntity h&&view.token().equals(h.token()))continue;
            if(arriving.contains(entity.getUUID()))continue;
            return "An unrelated occupant or house is inside the destination boundary.";
        }
        if (body == null || body.isRemoved() || partial) {
            // A partial PLACING recovery has no full placeable body. The custody
            // service independently validates just the still-reserved cells.
            for (var cell : view.cells()) {
                BlockPos pos = destination.offset(cell.offset());
                if (!actor.level().hasChunkAt(pos)) return "The placement recovery area must already be loaded.";
                if (!actor.level().getEntities((Entity)null, new AABB(pos).deflate(0.002), e -> e.isAlive()
                        && (!(e instanceof HouseBodyEntity h)||!view.token().equals(h.token()))).isEmpty())
                    return "An occupant blocks an unfinished destination cell.";
            }
            return null;
        }
        if (!sameView(body, view)) return "The moving floor no longer matches its custody record.";
        boolean wasFrozen = body.frozen(); body.setFrozen(false);
        List<Vec3> route=List.of(new Vec3(target.x,Math.max(body.getY(),target.y),target.z),target);
        var plan = HouseTransport.planRoute(body,route,this::participant);
        body.setFrozen(wasFrozen);
        if (!plan.accepted()) return plan.denial();
        Vec3 previous=body.position();
        for(Vec3 waypoint:route){
            String denied=routePermissions(actor,body.cells(),previous,waypoint,plan.occupants(),body.position());
            if(denied!=null)return denied;previous=waypoint;
        }
        placements.put(view.token(), new Placement(body.position(), target, plan.occupants()));
        HouseTransport.freeze(body,"Completing protected real-block placement.");
        return null;
    }

    @Override public String poseDenial(ServerPlayer actor, BodyView view, Vec3 proposed) {
        if (!view.dimension().equals(actor.level().dimension()) || !HouseBodyEntity.finite(proposed))
            return "The house must remain in its original dimension.";
        HouseBodyEntity body = bodies.get(view.token());
        if (body != null && !body.isRemoved() && !sameView(body, view)) return "The house floor disagrees with custody.";
        return routePermissions(actor, view.cells(), proposed, proposed, List.of(), proposed);
    }

    private String routePermissions(ServerPlayer actor, List<AssemblyCustodyService.HouseBlock> cells,
                                    Vec3 from, Vec3 to, List<HouseTransport.OccupantMove> occupants, Vec3 occupantOrigin) {
        ServerLevel level = actor.serverLevel();
        if (!HouseBodyEntity.finite(from) || !HouseBodyEntity.finite(to) || from.distanceToSqr(to) > 256)
            return "The requested movement exceeds the bounded prototype.";
        record PermissionCell(BlockPos pos, BlockState state) { }
        Set<PermissionCell> checked = new HashSet<>();
        int steps = Math.max(1, (int)Math.ceil(from.distanceTo(to)*2));
        for (int step=0; step<=steps; step++) {
            Vec3 origin = from.lerp(to, step/(double)steps);
            for (var cell : cells) {
                Vec3 base = origin.add(cell.offset().getX(), cell.offset().getY(), cell.offset().getZ());
                for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(base.add(0.001,0.001,0.001)),
                        BlockPos.containing(base.add(0.999,0.999,0.999)))) {
                    BlockPos position = p.immutable();
                    if (!checked.add(new PermissionCell(position, cell.state()))) continue;
                    if (checked.size() > 8192) return "Movement exceeds the bounded permission-check budget.";
                    String denied = BlockProtection.check(actor, level, position, Direction.UP, cell.state(), Operation.PLACE,
                            CarryConfig.strings(CarryConfig.CLAIM_MODS));
                    if (denied != null) return denied;
                }
            }
            for (var move : occupants) {
                ServerPlayer player = server.getPlayerList().getPlayer(move.player());
                if (player == null || player.level()!=level || !participant(player)) return "An occupant is no longer eligible.";
                Vec3 feet = move.from().add(origin.subtract(occupantOrigin));
                String denial = playerPositionDenial(player, feet);
                if (denial != null) return denial;
            }
        }
        return null;
    }
    private String playerPositionDenial(ServerPlayer player, Vec3 feet) {
        ServerLevel level = player.serverLevel();
        AABB bounds = SafeGround.bounds(player, feet);
        if (!SafeGround.loaded(level, bounds) || !level.getWorldBorder().isWithinBounds(bounds)
                || bounds.minY<level.getMinBuildHeight() || bounds.maxY>=level.getMaxBuildHeight())
            return "An occupant's destination is outside the loaded permitted world.";
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(bounds.minX,bounds.minY,bounds.minZ),
                BlockPos.containing(bounds.maxX,bounds.maxY,bounds.maxZ))) {
            if (!level.mayInteract(player,p)) return "World protection denies this occupant's destination.";
            String denial=ClaimProtection.denial(player,level,p,Operation.PLACE,CarryConfig.strings(CarryConfig.CLAIM_MODS));
            if(denial!=null)return "An occupant's own claim permissions deny house movement.";
        }
        return null;
    }

    public static void tick(MinecraftServer server) {
        HouseController self=get(server);
        long start=System.nanoTime();
        try {
          // EntityJoinLevelEvent precedes native registration. A server.execute
          // call can run inline there, so only this explicit Post-tick queue may
          // reconcile/discard saved views after their tracking callbacks exist.
          List<PendingLoad> loadedThisTick=List.copyOf(self.pendingLoads);
          self.pendingLoads.clear();
          for (PendingLoad pending : loadedThisTick) {
            // Read cancellation after every join listener has finished. NeoForge
            // can call onAddedToLevel even when that event rejected registration.
            if (pending.canceled().getAsBoolean()) self.removeView(pending.body());
            else self.pendingNativeLoads.add(pending.body());
          }
          for (HouseBodyEntity body : List.copyOf(self.pendingNativeLoads)) {
            if (body.isRemoved()) {
                self.removeView(body);
                continue;
            }
            if (!body.isAddedToLevel() || !(body.level() instanceof ServerLevel level)
                    || level.getEntity(body.getId()) != body) {
                // Native lookup can omit a registered hidden chunk, so absence
                // does not authorize discarding its saved view. Stop unverified
                // collision/transport registration and retry when visible. Weak
                // retention lets a rejected orphan disappear without a leak.
                HouseCollisions.removed(body);
                HouseTransport.removed(body);
                continue;
            }
            self.pendingNativeLoads.remove(body);
            HouseCollisions.added(body);
            HouseTransport.initialize(body);
            loaded(body);
          }
          for (var item : List.copyOf(self.bindings.entrySet())) {
            try {self.tickBinding(item.getValue());}
            catch(RuntimeException failure){
                CarryEverything.LOGGER.error("House {} movement failed; retaining custody and its floor",item.getKey(),failure);
                ServerPlayer owner=server.getPlayerList().getPlayer(item.getValue().owner);
                if(owner!=null)self.parkWithGrounding(owner,"House movement failed verification; the structure is parked for recovery.");
                else self.suspend(server,item.getKey(),"House movement failed verification.");
            }
          }
          if(server.getTickCount()%20==0) {
            for(HouseBodyEntity body:List.copyOf(self.pendingRetirement)) {
                if(body.isRemoved()||self.groundOccupants(body,false))self.removeView(body);
            }
            for(ServerPlayer player:server.getPlayerList().getPlayers()) {
                if(player.getPersistentData().contains(RECOVERY_KEY,10) && !self.isOccupant(player)) self.recoverPlayer(player);
            }
          }
        } finally {long elapsed=System.nanoTime()-start;self.measuredTicks++;self.totalTickNanos+=elapsed;self.maxTickNanos=Math.max(self.maxTickNanos,elapsed);}
    }
    public record Metrics(int boundHouses,int loadedFloors,long measuredTicks,double meanTickMicros,double maxTickMicros) { }
    public static Metrics metrics(MinecraftServer server){
        HouseController self=get(server);
        return new Metrics(self.bindings.size(),self.bodies.size(),self.measuredTicks,
                self.measuredTicks==0?0:self.totalTickNanos/(1000.0*self.measuredTicks),self.maxTickNanos/1000.0);
    }
    private void tickBinding(Binding binding) {
        HouseBodyEntity body=bodies.get(binding.token);
        ServerPlayer actor=server.getPlayerList().getPlayer(binding.owner);
        if(body==null || body.isRemoved() || actor==null){suspend(server,binding.token,"The carrier or floor is unavailable.");return;}
        String denial=AssemblyCustodyService.transportDenial(actor,binding.token);
        if(denial!=null){parkWithGrounding(actor,denial);return;}
        if(actor.level()!=body.level()){parkWithGrounding(actor,"A house cannot change dimension.");return;}
        if(binding.stage<binding.route.size() && actor.position().distanceToSqr(binding.lastCarrier)>0.01) {
            SafeGround.correctPosition(actor,binding.lastCarrier,binding.yaw,binding.pitch);
            feedback(actor,"Wait for the confirmed lift to finish.");
        }
        String membership=HouseTransport.prepareOccupants(body,this::participant);
        if(membership!=null){blocked(actor,body,binding,membership);return;}
        for(ServerPlayer occupant:HouseTransport.occupants(body))if(!occupant.getPersistentData().contains(RECOVERY_KEY,10)){
            Optional<Vec3> safe=groundOutside(occupant,body.getBoundingBox(),occupant.position());
            if(safe.isEmpty()){blocked(actor,body,binding,"New occupants need an authorized real-ground recovery location.");return;}
            rememberRecovery(occupant,body.token(),safe.get());
        }
        if(!HouseNetwork.readyForMovement(body)) {
            if(binding.waitingSince<0)binding.waitingSince=server.getTickCount();
            if(server.getTickCount()-binding.waitingSince>200){parkWithGrounding(actor,"An occupant did not acknowledge the moving floor; the house is parked.");return;}
            blocked(actor,body,binding,"Waiting for the occupant's moving-floor acknowledgement.");return;
        }
        binding.waitingSince=-1;
        Vec3 target=binding.stage<binding.route.size()?binding.route.get(binding.stage):overhead(actor,body.size());
        if(binding.stage>=binding.route.size() && actor.position().distanceToSqr(binding.lastCarrier)>4) {
            parkWithGrounding(actor,"An external teleport or excessive movement parked the house.");return;
        }
        body.setFrozen(false);
        var plan=body.planTranslation(target.subtract(body.position()),this::participant);
        if(!plan.accepted()){blocked(actor,body,binding,plan.denial());return;}
        denial=routePermissions(actor,body.cells(),body.position(),target,plan.occupants(),body.position());
        if(denial!=null){blocked(actor,body,binding,denial);return;}
        if(!body.commitTranslation(plan)){blocked(actor,body,binding,"Movement changed during validation; the house stayed parked.");return;}
        if(plan.from().distanceToSqr(plan.to())>1.0E-12) {
            var saved=AssemblyCustodyService.recordSafePose(actor,body.token(),body.position());
            if(!saved.success()){parkWithGrounding(actor,saved.message());return;}
        }
        if(binding.stage<binding.route.size())binding.stage++;
        binding.remember(actor);
    }
    private void blocked(ServerPlayer actor,HouseBodyEntity body,Binding binding,String reason){
        HouseTransport.freeze(body,reason);
        if(actor.position().distanceToSqr(binding.lastCarrier)>1.0E-8)
            SafeGround.correctPosition(actor,binding.lastCarrier,binding.yaw,binding.pitch);
        feedback(actor,reason);
    }
    private void feedback(ServerPlayer actor,String text){
        Integer last=feedbackAt.get(actor.getUUID());
        if(last==null || server.getTickCount()-last>=60){feedbackAt.put(actor.getUUID(),server.getTickCount());CarryInteractions.message(actor,text);}
    }

    @Override public void suspend(MinecraftServer ignored,UUID token,String reason){
        bindings.remove(token);Capture capture=captures.remove(token);placements.remove(token);
        HouseBodyEntity body=bodies.get(token);
        if(body!=null&&!body.isRemoved()){HouseTransport.freeze(body,reason);groundOccupants(body,true);}
        if(body==null&&capture!=null){
            AABB source=hull(Vec3.atLowerCornerOf(capture.candidate().sourceOrigin()),capture.candidate().size());
            boolean missingGround=false;
            for(var entry:capture.recovery().entrySet()){
                ServerPlayer player=server.getPlayerList().getPlayer(entry.getKey());
                if(player==null||!player.isAlive()||!source.inflate(0.05).intersects(player.getBoundingBox()))continue;
                Optional<Vec3> safe=Optional.of(entry.getValue()).filter(p->SafeGround.safe(player.serverLevel(),player,p)&&playerPositionDenial(player,p)==null);
                if(safe.isEmpty())safe=groundOutside(player,source,player.position());
                if(safe.isPresent()){SafeGround.move(player,safe.get());player.getPersistentData().remove(RECOVERY_KEY);}
                else missingGround=true;
            }
            if(missingGround){
                ServerLevel level=server.getLevel(capture.candidate().dimension());
                if(level!=null){
                    HouseBodyEntity emergency=new HouseBodyEntity(HouseEntities.BODY.get(),level);
                    emergency.initialize(new BodyView(token,capture.owner(),level.dimension(),Vec3.atLowerCornerOf(capture.candidate().sourceOrigin()),
                            capture.candidate().size(),capture.candidate().containsSpawner(),capture.candidate().cells()));
                    HouseTransport.freeze(emergency,"Recovery floor only; partial custody cannot be placed elsewhere.");
                    if(level.addFreshEntity(emergency)){bodies.put(token,emergency);pendingRetirement.add(emergency);}else HouseTransport.removed(emergency);
                }
            }
        }
    }
    @Override public void worldPlaced(MinecraftServer ignored,UUID token,BlockPos destination){
        bindings.remove(token);
        HouseBodyEntity body=bodies.get(token);Placement placement=placements.remove(token);
        if(body==null||body.isRemoved())return;
        HouseTransport.freeze(body,"Placed as real blocks; handing occupants to their real floor.");
        if(placement!=null && placement.to().equals(Vec3.atLowerCornerOf(destination))) {
            for(var move:placement.occupants()){
                ServerPlayer player=server.getPlayerList().getPlayer(move.player());
                if(player==null||player.level()!=body.level()||!HouseTransport.occupants(body).contains(player))continue;
                Vec3 target=player.position().add(placement.to().subtract(placement.from()));
                if(SafeGround.safe(player.serverLevel(),player,target)&&playerPositionDenial(player,target)==null){
                    SafeGround.move(player,target);player.getPersistentData().remove(RECOVERY_KEY);
                }
            }
        }
        if(!groundOccupants(body,false))pendingRetirement.add(body);
        else HouseTransport.releaseOccupants(body);
    }
    @Override public void retire(MinecraftServer ignored,UUID token){
        bindings.remove(token);captures.remove(token);placements.remove(token);
        HouseBodyEntity body=bodies.get(token);if(body==null||body.isRemoved())return;
        if(!groundOccupants(body,false)){HouseTransport.freeze(body,"Waiting for safe occupant egress after placement.");pendingRetirement.add(body);return;}
        removeView(body);
    }
    private void removeView(HouseBodyEntity body){
        HouseTransport.releaseOccupants(body);HouseTransport.removed(body);HouseCollisions.removed(body);
        pendingRetirement.remove(body);pendingNativeLoads.remove(body);bodies.remove(body.token(),body);body.discard();
    }

    public static BlockCarryService.Result park(ServerPlayer actor){
        var result=AssemblyCustodyService.park(actor);
        var status=AssemblyCustodyService.status(actor);
        if(status.isPresent())body(actor.server,status.get().token()).ifPresent(b->get(actor.server).groundOccupants(b,true));
        return result;
    }
    public static void cancel(ServerPlayer actor){
        AssemblyCustodyService.cancelCapture(actor);HouseSelection.clear(actor);
        get(actor.server).captures.entrySet().removeIf(e->e.getValue().owner().equals(actor.getUUID()));
    }
    private void parkWithGrounding(ServerPlayer actor,String reason){
        var status=AssemblyCustodyService.status(actor);
        AssemblyCustodyService.park(actor);
        if(status.isPresent()){
            HouseBodyEntity body=bodies.get(status.get().token());
            if(body!=null){HouseTransport.freeze(body,reason);groundOccupants(body,true);}
        }
        feedback(actor,reason);
    }
    public static void onLogout(ServerPlayer player){
        HouseController self=get(player.server);
        self.parkAssociated(player,"A carrier or occupant disconnected; the house is safely parked.");
        self.recoverPlayer(player);AssemblyCustodyService.onLogout(player);HouseSelection.clear(player);
    }
    public static void onDeath(ServerPlayer player){
        HouseController self=get(player.server);
        self.parkAssociated(player,"A carrier or occupant died; the house is safely parked.");
        AssemblyCustodyService.onDeath(player);HouseSelection.clear(player);
    }
    public static void onLogin(ServerPlayer player){get(player.server).recoverPlayer(player);}
    public static void participationChanged(ServerPlayer player){
        if(!player.getPersistentData().getBoolean(CarryManager.ALLOW_KEY))get(player.server).parkAssociated(player,"An occupant disabled participation; the house is parked.");
    }
    private void parkAssociated(ServerPlayer player,String reason){
        for(HouseBodyEntity body:List.copyOf(bodies.values()))if(!body.isRemoved()
                && (body.owner().equals(player.getUUID())||HouseTransport.memberIds(body).contains(player.getUUID())||HouseTransport.occupants(body).contains(player))){
            ServerPlayer owner=server.getPlayerList().getPlayer(body.owner());
            if(owner!=null)AssemblyCustodyService.park(owner);else suspend(server,body.token(),reason);
            HouseTransport.freeze(body,reason);groundOccupants(body,true);
        }
    }
    public static boolean blockDimensionTravel(Entity entity){
        if(entity instanceof HouseBodyEntity)return true;
        if(!(entity instanceof ServerPlayer player))return false;
        HouseController self=get(player.server);
        if(!AssemblyCustodyService.hasCustody(player)&&!self.isOccupant(player))return false;
        self.parkAssociated(player,"Place or recover the house before dimension travel.");
        self.feedback(player,"The walking-house prototype stays in its original dimension. Place or recover it before traveling.");
        return true;
    }
    public static boolean isInsideHouse(ServerPlayer player){return get(player.server).isOccupant(player);}
    private boolean isOccupant(ServerPlayer player){
        return bodies.values().stream().anyMatch(b->!b.isRemoved()&&b.level()==player.level()
                && (HouseTransport.memberIds(b).contains(player.getUUID())||HouseTransport.occupants(b).contains(player)));
    }

    private boolean groundOccupants(HouseBodyEntity body,boolean pop){
        boolean all=true,moved=false;
        for(ServerPlayer player:HouseTransport.occupants(body)){
            if(!player.isAlive())continue;
            // On successful placement the newly real floor can keep its occupants.
            if(!pop&&SafeGround.safe(player.serverLevel(),player,player.position())
                    && !HouseCollisions.intersects(player.level(),player.getBoundingBox(),body.token())
                    && playerPositionDenial(player,player.position())==null){player.getPersistentData().remove(RECOVERY_KEY);continue;}
            Optional<Vec3> ground=recoveryPoint(player).filter(p->SafeGround.safe(player.serverLevel(),player,p)
                    && !HouseCollisions.intersects(player.level(),SafeGround.bounds(player,p),null)
                    && !body.getBoundingBox().intersects(SafeGround.bounds(player,p))&&playerPositionDenial(player,p)==null);
            if(ground.isEmpty())ground=groundOutside(player,body.getBoundingBox(),player.position());
            if(ground.isPresent()){
                SafeGround.move(player,ground.get());player.getPersistentData().remove(RECOVERY_KEY);moved=true;
            }else{all=false;HouseTransport.freeze(body,"No safe real ground is currently available; the floor remains solid.");}
        }
        if(all)HouseTransport.releaseOccupants(body);
        if(pop&&moved&&CarryConfig.POP_VOLUME.get()>0)body.level().playSound(null,body.getX(),body.getY(),body.getZ(),
                SoundEvents.BUBBLE_COLUMN_BUBBLE_POP,SoundSource.PLAYERS,CarryConfig.POP_VOLUME.get().floatValue(),1.15F);
        return all;
    }
    private Optional<Vec3> groundOutside(ServerPlayer player,AABB excluded,Vec3 near){
        ServerLevel level=player.serverLevel();
        List<Vec3> starts=List.of(near,new Vec3(excluded.minX-1,near.y,excluded.minZ-1),
                new Vec3(excluded.maxX+1,near.y,excluded.minZ-1),new Vec3(excluded.minX-1,near.y,excluded.maxZ+1),
                new Vec3(excluded.maxX+1,near.y,excluded.maxZ+1));
        for(Vec3 start:starts){
            Optional<Vec3> p=SafeGround.find(level,player,start,2,16);
            if(p.isPresent()&&!excluded.inflate(0.02).intersects(SafeGround.bounds(player,p.get()))
                    && !HouseCollisions.intersects(level,SafeGround.bounds(player,p.get()),null)
                    && playerPositionDenial(player,p.get())==null
                    && level.getEntities(player,SafeGround.bounds(player,p.get()).deflate(0.01),e->e.isAlive()&&!(e instanceof HouseBodyEntity)).isEmpty())return p;
        }
        return Optional.empty();
    }
    private static void rememberRecovery(ServerPlayer player,UUID token,Vec3 point){
        CompoundTag tag=new CompoundTag();tag.putUUID("token",token);
        tag.putString("dimension",player.level().dimension().location().toString());
        tag.putDouble("x",point.x);tag.putDouble("y",point.y);tag.putDouble("z",point.z);
        player.getPersistentData().put(RECOVERY_KEY,tag);
    }
    private Optional<Vec3> recoveryPoint(ServerPlayer player){
        if(!player.getPersistentData().contains(RECOVERY_KEY,10))return Optional.empty();
        CompoundTag tag=player.getPersistentData().getCompound(RECOVERY_KEY);
        if(!tag.getString("dimension").equals(player.level().dimension().location().toString()))return Optional.empty();
        Vec3 point=new Vec3(tag.getDouble("x"),tag.getDouble("y"),tag.getDouble("z"));
        return HouseBodyEntity.finite(point)?Optional.of(point):Optional.empty();
    }
    private void recoverPlayer(ServerPlayer player){
        if(!player.getPersistentData().contains(RECOVERY_KEY,10))return;
        // A single server-recorded prior ground site is bounded recovery, not
        // exploratory chunk loading for a selection, route or destination.
        recoveryPoint(player).ifPresent(p->{BlockPos pos=BlockPos.containing(p);
            if(!player.serverLevel().hasChunkAt(pos))player.serverLevel().getChunk(pos.getX()>>4,pos.getZ()>>4);});
        Optional<Vec3> ground=recoveryPoint(player).filter(p->SafeGround.safe(player.serverLevel(),player,p)
                && !HouseCollisions.intersects(player.level(),SafeGround.bounds(player,p),null)&&playerPositionDenial(player,p)==null);
        if(ground.isEmpty())ground=groundOutside(player,new AABB(player.position(),player.position()).inflate(0.01),player.position());
        if(ground.isPresent()){SafeGround.move(player,ground.get());player.getPersistentData().remove(RECOVERY_KEY);}
    }
    public static void queueLoaded(HouseBodyEntity body,BooleanSupplier canceled){
        if(body.level() instanceof ServerLevel level&&body.loadedFromDisk()&&!body.isRemoved())
            get(level.getServer()).pendingLoads.add(new PendingLoad(body,canceled));
    }
    private static void loaded(HouseBodyEntity body){
        if(!(body.level() instanceof ServerLevel level)||!body.initialized()||!body.loadedFromDisk())return;
        HouseController self=get(level.getServer());
        var view=AssemblyCustodyService.bodyView(level.getServer(),body.token());
        HouseBodyEntity existing=self.bodies.get(body.token());
        if(view.isEmpty()||!sameView(body,view.get())||(existing!=null&&!existing.isRemoved()&&existing!=body)){
            HouseTransport.freeze(body,"Stale collision view; awaiting safe removal.");
            if(self.groundOccupants(body,false))self.removeView(body);
            else {self.bodies.putIfAbsent(body.token(),body);self.pendingRetirement.add(body);}
            return;
        }
        self.bodies.put(body.token(),body);HouseTransport.freeze(body,"Saved floor is parked; explicit custody recovery is required.");
        self.groundOccupants(body,false);
    }
    private static boolean sameView(HouseBodyEntity body,BodyView view){
        return body.token().equals(view.token())&&body.owner().equals(view.owner())&&body.level().dimension().equals(view.dimension())
                &&body.size().equals(view.size())&&body.cells().equals(view.cells());
    }
    private static AABB hull(Vec3 origin,BlockPos size){return new AABB(origin.x,origin.y,origin.z,origin.x+size.getX(),origin.y+size.getY(),origin.z+size.getZ());}
    public static void stopping(MinecraftServer server){
        HouseController self=get(server);
        for(HouseBodyEntity body:List.copyOf(self.bodies.values()))if(!body.isRemoved()){
            HouseTransport.freeze(body,"Server stopping; house remains in durable custody.");self.groundOccupants(body,false);
        }
        AssemblyCustodyService.onServerStopping(server);
    }
    public static void forget(MinecraftServer server){INSTANCES.remove(server);HouseSelection.forget(server);HouseTransport.clear();}
}
