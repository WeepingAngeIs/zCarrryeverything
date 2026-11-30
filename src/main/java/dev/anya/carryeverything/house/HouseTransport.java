package dev.anya.carryeverything.house;

import dev.anya.carryeverything.CarryEverything;
import dev.anya.carryeverything.block.AssemblyCustodyService.HouseBlock;
import dev.anya.carryeverything.house.network.HouseNetwork;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Bounded translation plans. Custody and claim authorization remain with the controller/journal. */
public final class HouseTransport {
    private static final int MAX_OCCUPANTS = 16;
    private static final int HISTORY_LIMIT = 128;
    private static final Map<HouseBodyEntity, State> STATES = new WeakHashMap<>();
    private static long planningCalls, planningNanos, maxPlanningNanos, committedMoves;
    private HouseTransport() {}

    private static final class State {
        final LinkedHashMap<Long, Vec3> origins = new LinkedHashMap<>();
        final Set<UUID> members = new LinkedHashSet<>();
        Predicate<ServerPlayer> participation = player -> false;
        String freezeReason = "";
    }

    public record OccupantMove(UUID player, Vec3 from, Vec3 to, AABB bounds) {}
    private record NativeState(ServerPlayer player, Vec3 position, Vec3 velocity, float fallDistance,
                               boolean onGround, boolean verticalBelow, boolean horizontalCollision,
                               boolean verticalCollision, boolean minorHorizontalCollision,
                               Optional<BlockPos> supportingBlock) {
        static NativeState capture(ServerPlayer player) {
            return new NativeState(player, player.position(), player.getDeltaMovement(), player.fallDistance,
                    player.onGround(), player.verticalCollisionBelow, player.horizontalCollision,
                    player.verticalCollision, player.minorHorizontalCollision, player.mainSupportingBlockPos);
        }
        void restore() {
            player.setPos(position); player.setDeltaMovement(velocity); player.fallDistance = fallDistance;
            player.setOnGround(onGround); player.verticalCollisionBelow = verticalBelow;
            player.horizontalCollision = horizontalCollision; player.verticalCollision = verticalCollision;
            player.minorHorizontalCollision = minorHorizontalCollision; player.mainSupportingBlockPos = supportingBlock;
            player.connection.resetPosition();
        }
    }

    /** Opaque and immutable; a preflight mask is never a committable move. */
    public static final class MovePlan {
        private final UUID bodyId;
        private final UUID token;
        private final long revision;
        private final Vec3 from, to;
        private final List<OccupantMove> occupants;
        private final String denial;
        private final Predicate<ServerPlayer> participation;
        private final boolean capturePreflight;
        private MovePlan(HouseBodyEntity body, Vec3 to, List<OccupantMove> occupants, String denial,
                         Predicate<ServerPlayer> participation, boolean capturePreflight) {
            this.bodyId = body.getUUID(); this.token = body.token(); this.revision = body.revision();
            this.from = body.position(); this.to = to; this.occupants = List.copyOf(occupants); this.denial = denial;
            this.participation = participation; this.capturePreflight = capturePreflight;
        }
        public UUID token() { return token; }
        public long revision() { return revision; }
        public Vec3 from() { return from; }
        public Vec3 to() { return to; }
        public List<OccupantMove> occupants() { return occupants; }
        public String denial() { return denial; }
        public boolean accepted() { return denial == null; }
        public boolean capturePreflight() { return capturePreflight; }
    }

    static void initialize(HouseBodyEntity body) {
        if (body.level().isClientSide || !body.initialized() || !body.isAddedToLevel()) return;
        State state = STATES.computeIfAbsent(body, ignored -> new State());
        state.origins.put(body.revision(), body.position());
    }

    public static MovePlan plan(HouseBodyEntity body, Vec3 delta, Predicate<ServerPlayer> participation) {
        return measuredPlan(body, delta, participation, Set.of(), false);
    }

    /** Establish a stationary floor and per-occupant baseline before the first lift or resume. */
    public static String prepareOccupants(HouseBodyEntity body, Predicate<ServerPlayer> participation) {
        MovePlan plan = plan(body, Vec3.ZERO, participation);
        if (!plan.accepted()) return plan.denial();
        return commit(body, plan) ? null : "The occupant set changed while the house was being prepared";
    }

    public static MovePlan planCapture(HouseBodyEntity body, Vec3 delta, Predicate<ServerPlayer> participation, Set<BlockPos> sourceCells) {
        if (!validCaptureMask(body, sourceCells))
            return new MovePlan(body, body.position(), List.of(), "Capture preflight no longer matches the exact source cells", participation, true);
        return measuredPlan(body, delta, participation, Set.copyOf(sourceCells), true);
    }

    public record RoutePlan(boolean accepted, String denial, List<Vec3> origins, List<OccupantMove> occupants) {
        public RoutePlan { origins = List.copyOf(origins); occupants = List.copyOf(occupants); }
    }

    /** Virtual route only; the exact source mask cannot be used by a real move. */
    public static RoutePlan planCaptureRoute(HouseBodyEntity body, List<Vec3> origins,
                                                Predicate<ServerPlayer> participation, Set<BlockPos> sourceCells) {
        if (!validCaptureMask(body, sourceCells))
            return new RoutePlan(false, "Capture route no longer matches its exact source", List.of(), List.of());
        return virtualRoute(body, origins, participation, Set.copyOf(sourceCells), true);
    }

    /** Ordinary non-destructive route preflight: no source cells are ever ignored. */
    public static RoutePlan planRoute(HouseBodyEntity body, List<Vec3> origins, Predicate<ServerPlayer> participation) {
        return virtualRoute(body, origins, participation, Set.of(), false);
    }

    private static RoutePlan virtualRoute(HouseBodyEntity body, List<Vec3> origins,
                                          Predicate<ServerPlayer> participation, Set<BlockPos> mask, boolean capture) {
        if (origins == null || origins.isEmpty() || origins.size() > 3)
            return new RoutePlan(false, "A house route needs one to three waypoints", List.of(), List.of());
        Vec3 previous = body.position(); double length = 0;
        for (Vec3 origin : origins) {
            if (!HouseBodyEntity.finite(origin) || previous.distanceTo(origin) > 16)
                return new RoutePlan(false, "Each house route segment must be at most sixteen blocks", origins, List.of());
            length += previous.distanceTo(origin); previous = origin;
        }
        if (length > 32) return new RoutePlan(false, "The house route exceeds thirty-two blocks", origins, List.of());
        MovePlan initial = measuredPlan(body, Vec3.ZERO, participation, mask, capture);
        if (!initial.accepted()) return new RoutePlan(false, initial.denial(), origins, initial.occupants());
        previous = body.position();
        for (Vec3 origin : origins) {
            Vec3 displacement = previous.subtract(body.position()), delta = origin.subtract(previous);
            List<OccupantMove> moved = initial.occupants().stream().map(occupant -> new OccupantMove(occupant.player(),
                    occupant.from().add(displacement), occupant.from().add(displacement).add(delta), occupant.bounds().move(displacement))).toList();
            String denial = validateSweeps(body, previous, delta, moved, mask);
            if (denial != null) return new RoutePlan(false, denial, origins, initial.occupants());
            previous = origin;
        }
        return new RoutePlan(true, null, origins, initial.occupants());
    }

    private static MovePlan measuredPlan(HouseBodyEntity body, Vec3 delta, Predicate<ServerPlayer> participation,
                                         Set<BlockPos> ignoredSource, boolean capture) {
        long start = System.nanoTime();
        try { return computePlan(body, delta, participation, ignoredSource, capture); }
        catch (RuntimeException failure) {
            CarryEverything.LOGGER.debug("House {} preflight failed closed", body.token(), failure);
            return new MovePlan(body, body.position(), List.of(), "House collision or eligibility validation could not be completed safely", participation, capture);
        }
        finally {
            long elapsed = System.nanoTime() - start;
            planningCalls++; planningNanos += elapsed; maxPlanningNanos = Math.max(maxPlanningNanos, elapsed);
        }
    }

    private static MovePlan computePlan(HouseBodyEntity body, Vec3 delta, Predicate<ServerPlayer> participation,
                                        Set<BlockPos> ignoredSource, boolean capture) {
        Vec3 to = body.position().add(delta);
        String denial = null;
        if (!(body.level() instanceof ServerLevel) || !body.initialized() || body.isRemoved()) denial = "The house view is unavailable";
        else if (!HouseBodyEntity.finite(delta) || delta.lengthSqr() > 256) denial = "House translation exceeds the bounded lift distance";
        else if (!capture && body.frozen() && delta.lengthSqr() > 1.0E-12) denial = "The house is parked; resume it before moving";
        else if (!capture && delta.lengthSqr() > 1.0E-12 && !HouseNetwork.readyForMovement(body)) denial = "Waiting for an occupant's moving-floor acknowledgement";
        if (denial != null) return new MovePlan(body, to, List.of(), denial, participation, capture);

        State state = STATES.get(body);
        Set<UUID> priorMembers = state == null ? Set.of() : state.members;
        List<OccupantMove> moves = new ArrayList<>();
        Set<UUID> moving = new HashSet<>();
        AABB hull = body.getBoundingBox();
        for (Entity entity : body.level().getEntities(body, hull.inflate(0.05, 3.0, 0.05))) {
            if (!entity.isAlive() || entity.isRemoved() || entity instanceof HouseBodyEntity || entity.getUUID().equals(body.owner())) continue;
            boolean support = HouseCollisions.supports(body, entity.getBoundingBox());
            boolean inside = hull.contains(entity.position().add(0, Math.min(entity.getBbHeight() / 2.0, 0.9), 0));
            if (!support && !inside) continue;
            if (!(entity instanceof ServerPlayer player))
                return new MovePlan(body, to, moves, "The small house prototype permits only participating player occupants", participation, capture);
            if (!player.isAlive() || player.isSpectator() || player.isPassenger() || player.isSleeping()
                    || !participation.test(player) || !HouseNetwork.capable(player) || !HouseNetwork.canEnter(player, body))
                return new MovePlan(body, to, moves, "Every occupant must participate and acknowledge the house movement protocol", participation, capture);
            if (!support && !priorMembers.contains(player.getUUID()))
                return new MovePlan(body, to, moves, "An entering occupant must stand on the selected house floor", participation, capture);
            if (moves.size() >= MAX_OCCUPANTS)
                return new MovePlan(body, to, moves, "This prototype supports at most " + MAX_OCCUPANTS + " house occupants", participation, capture);
            moving.add(player.getUUID());
            moves.add(new OccupantMove(player.getUUID(), player.position(), player.position().add(delta), player.getBoundingBox()));
        }

        denial = validateSweeps(body, body.position(), delta, moves, ignoredSource);
        return new MovePlan(body, to, moves, denial, participation, capture);
    }

    private static String validateSweeps(HouseBodyEntity body, Vec3 from, Vec3 delta,
                                          List<OccupantMove> moves, Set<BlockPos> ignoredSource) {
        Set<UUID> moving = moves.stream().map(OccupantMove::player).collect(java.util.stream.Collectors.toSet());
        List<VoxelShape> houseShapes = body.relativeShapes().stream().map(shape -> shape.move(from.x, from.y, from.z)).toList();
        for (VoxelShape shape : houseShapes) for (AABB part : shape.toAabbs()) {
            AABB sweep = HouseCollisions.sweep(part, delta);
            String denial = HouseCollisions.sweptObstruction(body.level(), part, delta, null, ignoredSource, body.token());
            if (denial != null) return denial;
            for (Entity other : body.level().getEntities(body, sweep.deflate(HouseCollisions.EPSILON))) {
                if (!other.isAlive() || other.isRemoved() || other instanceof HouseBodyEntity || moving.contains(other.getUUID())) continue;
                if (HouseCollisions.intersectsSweep(part, delta, other.getBoundingBox()))
                    return "A destination occupant or entity obstructs the moving house";
            }
        }
        for (OccupantMove move : moves) {
            ServerPlayer player = ((ServerLevel) body.level()).getServer().getPlayerList().getPlayer(move.player());
            if (player == null) return "An occupant disconnected during preflight";
            String denial = HouseCollisions.sweptObstruction(body.level(), move.bounds(), delta, player, ignoredSource, body.token());
            if (denial != null) return denial;
            VoxelShape relativePlayer = Shapes.create(move.bounds().deflate(HouseCollisions.EPSILON));
            for (VoxelShape houseShape : houseShapes)
                if (Shapes.joinIsNotEmpty(houseShape, relativePlayer, BooleanOp.AND))
                    return "An occupant already intersects a house wall or ceiling";
            AABB sweep = HouseCollisions.sweep(move.bounds(), delta).deflate(HouseCollisions.EPSILON);
            for (Entity other : body.level().getEntities(player, sweep)) {
                if (!other.isAlive() || other.isRemoved() || other instanceof HouseBodyEntity || moving.contains(other.getUUID())) continue;
                if (HouseCollisions.intersectsSweep(move.bounds(), delta, other.getBoundingBox()))
                    return "An entity obstructs an occupant's safe translation";
            }
        }
        return null;
    }

    private static boolean validCaptureMask(HouseBodyEntity body, Set<BlockPos> mask) {
        if (!(body.level() instanceof ServerLevel) || !body.initialized() || mask == null || mask.size() != body.cells().size()) return false;
        BlockPos origin = BlockPos.containing(body.position());
        if (body.position().distanceToSqr(Vec3.atLowerCornerOf(origin)) > 1.0E-12) return false;
        for (HouseBlock cell : body.cells()) {
            BlockPos source = origin.offset(cell.offset());
            if (!mask.contains(source) || !body.level().hasChunkAt(source) || body.level().getBlockState(source) != cell.state()) return false;
        }
        return true;
    }

    public static boolean commit(HouseBodyEntity body, MovePlan plan) {
        if (plan == null || !plan.accepted() || plan.capturePreflight || !body.isAddedToLevel() || !(body.level() instanceof ServerLevel level)
                || !body.getUUID().equals(plan.bodyId) || !body.token().equals(plan.token)
                || body.revision() != plan.revision || body.position().distanceToSqr(plan.from) > 1.0E-12) return false;
        Vec3 delta = plan.to.subtract(plan.from);
        MovePlan fresh = measuredPlan(body, delta, plan.participation, Set.of(), false);
        if (!fresh.accepted() || !sameOccupants(plan.occupants, fresh.occupants)) return false;
        State state = STATES.computeIfAbsent(body, ignored -> new State());
        state.participation = plan.participation;
        if (delta.lengthSqr() <= 1.0E-12) {
            updateMembers(body, state, fresh.occupants.stream().map(OccupantMove::player).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new)));
            return true;
        }
        Vec3 oldOrigin = body.position();
        Map<UUID, NativeState> before = new LinkedHashMap<>();
        for (OccupantMove move : fresh.occupants) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(move.player());
            if (player == null || player.level() != level) return false;
            before.put(move.player(), NativeState.capture(player));
        }
        body.setPos(plan.to);
        try {
            for (OccupantMove move : fresh.occupants) {
                ServerPlayer player = level.getServer().getPlayerList().getPlayer(move.player());
                if (player == null || player.level() != level) throw new IllegalStateException("Occupant disappeared during commit");
                NativeState original = before.get(move.player());
                HouseCollisions.withoutOwnBody(body.token(), () -> { player.move(MoverType.SELF, delta); return null; });
                if (player.position().distanceToSqr(move.to()) > 1.0E-8) throw new IllegalStateException("Native collision disagreed with the movement plan");
                player.setDeltaMovement(original.velocity()); player.fallDistance = original.fallDistance();
                if (original.onGround() && HouseCollisions.supports(body, player.getBoundingBox())) {
                    player.setOnGround(true); player.verticalCollisionBelow = true;
                }
                // Shift vanilla's accepted movement baseline only by our already
                // validated translation. Its normal speed/collision checks still run.
                player.connection.resetPosition();
            }
        } catch (RuntimeException failure) {
            body.setPos(oldOrigin);
            for (NativeState original : before.values()) if (original.player().level() == level && !original.player().isRemoved()) original.restore();
            state.freezeReason = "Native movement failed; the house remains safely parked";
            body.setFrozen(true);
            CarryEverything.LOGGER.warn("House {} movement froze without releasing custody: {}", body.token(), failure.toString());
            return false;
        }
        if (delta.lengthSqr() > 1.0E-12) {
            body.advance(plan.to);
            state.origins.put(body.revision(), body.position());
            while (state.origins.size() > HISTORY_LIMIT) state.origins.remove(state.origins.keySet().iterator().next());
            committedMoves++;
        }
        updateMembers(body, state, fresh.occupants.stream().map(OccupantMove::player).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new)));
        HouseNetwork.sendPose(body);
        return true;
    }

    private static boolean sameOccupants(List<OccupantMove> a, List<OccupantMove> b) {
        if (a.size() != b.size()) return false;
        for (OccupantMove first : a) {
            OccupantMove second = b.stream().filter(candidate -> candidate.player().equals(first.player())).findFirst().orElse(null);
            if (second == null || first.from().distanceToSqr(second.from()) > 1.0E-10 || !first.bounds().equals(second.bounds())) return false;
        }
        return true;
    }

    private static void updateMembers(HouseBodyEntity body, State state, Set<UUID> current) {
        for (UUID previous : Set.copyOf(state.members)) if (!current.contains(previous)) {
            state.members.remove(previous); HouseNetwork.leave(previous, body.token());
        }
        for (UUID next : current) if (state.members.add(next) && body.level() instanceof ServerLevel level) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(next);
            if (player != null) HouseNetwork.enter(player, body);
        }
    }

    static void tick(HouseBodyEntity body) {
        State state = STATES.get(body);
        if (state == null || body.loadedFromDisk()) return;
        Set<UUID> remaining = new LinkedHashSet<>();
        for (UUID member : state.members) if (body.level() instanceof ServerLevel level) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(member);
            if (player != null && player.level() == level && player.isAlive()
                    && (HouseCollisions.supports(body, player.getBoundingBox())
                    || body.getBoundingBox().inflate(0.03).contains(player.position().add(0, Math.min(0.9, player.getBbHeight() / 2), 0)))) remaining.add(member);
        }
        updateMembers(body, state, remaining);
        // A stationary/frozen floor remains real. Membership never grants flight;
        // ordinary collision supports a person until they actually step off it.
    }

    public static List<ServerPlayer> occupants(HouseBodyEntity body) {
        if (!(body.level() instanceof ServerLevel level)) return List.of();
        List<ServerPlayer> result = new ArrayList<>();
        for (ServerPlayer player : level.players()) if (!player.getUUID().equals(body.owner())
                && (HouseCollisions.supports(body, player.getBoundingBox())
                || body.getBoundingBox().contains(player.position().add(0, Math.min(0.9, player.getBbHeight() / 2), 0)))) result.add(player);
        return List.copyOf(result);
    }
    public static Set<UUID> memberIds(HouseBodyEntity body) {
        State state = STATES.get(body); return state == null ? Set.of() : Set.copyOf(state.members);
    }
    public static Optional<Vec3> originAt(HouseBodyEntity body, long revision) {
        State state = STATES.get(body); return state == null ? Optional.empty() : Optional.ofNullable(state.origins.get(revision));
    }
    public static Optional<HouseBodyEntity> find(Level level, UUID token) {
        return STATES.keySet().stream().filter(body -> body.level() == level && body.isAddedToLevel() && !body.isRemoved() && token.equals(body.token())).findFirst();
    }
    public static void freeze(HouseBodyEntity body, String reason) {
        STATES.computeIfAbsent(body, ignored -> new State()).freezeReason = reason;
        body.setFrozen(true);
    }
    public static String freezeReason(HouseBodyEntity body) {
        State state = STATES.get(body); return state == null ? "" : state.freezeReason;
    }
    public static void releaseOccupants(HouseBodyEntity body) {
        State state = STATES.get(body);
        if (state != null) updateMembers(body, state, Set.of());
    }
    public static void removed(HouseBodyEntity body) {
        if (body.level().isClientSide) return;
        releaseOccupants(body); STATES.remove(body);
    }
    public static void clear() { STATES.clear(); HouseCollisions.clear(); planningCalls = planningNanos = maxPlanningNanos = committedMoves = 0; }
    public record Metrics(int activeBodies, long planningCalls, double meanPlanMicros, double maxPlanMicros, long committedMoves) {}
    public static Metrics metrics() {
        return new Metrics((int) STATES.keySet().stream().filter(body -> !body.isRemoved()).count(), planningCalls,
                planningCalls == 0 ? 0 : planningNanos / (1000.0 * planningCalls), maxPlanningNanos / 1000.0, committedMoves);
    }
}
