package dev.anya.carryeverything.house;

import dev.anya.carryeverything.block.AssemblyCustodyService.HouseBlock;
import dev.anya.carryeverything.carry.SafeGround;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Actual per-cell collision, shared by vanilla movement and transaction preflight. */
public final class HouseCollisions {
    public static final double EPSILON = 1.0E-5;
    private static final ThreadLocal<UUID> TRANSPORT_IGNORE = new ThreadLocal<>();
    private static final Map<Level, Set<HouseBodyEntity>> PRESENT = new ConcurrentHashMap<>();
    private HouseCollisions() {}

    static List<VoxelShape> relativeShapes(Level level, List<HouseBlock> cells) {
        Map<BlockPos, BlockState> states = new HashMap<>();
        for (HouseBlock cell : cells) states.put(cell.offset(), cell.state());
        BlockGetter view = new BlockGetter() {
            @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
            @Override public BlockState getBlockState(BlockPos pos) { return states.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
            @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
            @Override public int getHeight() { return level.getHeight(); }
            @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
        };
        List<VoxelShape> shapes = new ArrayList<>();
        for (HouseBlock cell : cells) {
            VoxelShape shape = cell.state().getCollisionShape(view, cell.offset(), CollisionContext.empty());
            if (!shape.isEmpty()) {
                AABB bounds = shape.bounds();
                if (bounds.minX < -EPSILON || bounds.minY < -EPSILON || bounds.minZ < -EPSILON
                        || bounds.maxX > 1 + EPSILON || bounds.maxY > 1 + EPSILON || bounds.maxZ > 1 + EPSILON)
                    throw new IllegalArgumentException("The prototype cannot carry collision geometry extending beyond its block cell");
                shapes.add(shape.move(cell.offset().getX(), cell.offset().getY(), cell.offset().getZ()));
            }
        }
        return List.copyOf(shapes);
    }

    public static List<VoxelShape> append(Entity entity, Level level, AABB query, List<VoxelShape> vanilla) {
        if (entity instanceof HouseBodyEntity) return vanilla;
        List<VoxelShape> added = shapes(level, query, TRANSPORT_IGNORE.get());
        if (added.isEmpty()) return vanilla;
        List<VoxelShape> combined = new ArrayList<>(vanilla.size() + added.size());
        combined.addAll(vanilla); combined.addAll(added);
        return combined;
    }

    public static List<VoxelShape> shapes(Level level, AABB query, UUID ignoredToken) {
        List<VoxelShape> result = new ArrayList<>();
        for (HouseBodyEntity body : bodies(level, query)) {
            if (body.token().equals(ignoredToken)) continue;
            for (VoxelShape shape : body.worldShapes()) if (shape.bounds().intersects(query)) result.add(shape);
        }
        return result;
    }

    public static List<HouseBodyEntity> bodies(Level level, AABB query) {
        Set<HouseBodyEntity> bodies = PRESENT.get(level);
        if (bodies == null) return List.of();
        AABB expanded = query.inflate(0.002);
        // The view's origin is a corner, and its hull can cross several entity
        // sections. Query the registered hulls directly rather than relying on
        // vanilla's ordinary small-entity section-search padding.
        return bodies.stream().filter(body -> body.initialized() && !body.isRemoved()
                && body.getBoundingBox().intersects(expanded)).toList();
    }

    static void added(HouseBodyEntity body) {
        PRESENT.computeIfAbsent(body.level(), ignored -> ConcurrentHashMap.newKeySet()).add(body);
    }
    static void removed(HouseBodyEntity body) {
        PRESENT.computeIfPresent(body.level(), (level, bodies) -> {
            bodies.remove(body); return bodies.isEmpty() ? null : bodies;
        });
    }
    static void clear() { PRESENT.clear(); }

    public static boolean intersects(Level level, AABB box, UUID ignoredToken) {
        VoxelShape target = Shapes.create(box.deflate(EPSILON));
        for (VoxelShape shape : shapes(level, box, ignoredToken))
            if (Shapes.joinIsNotEmpty(shape, target, BooleanOp.AND)) return true;
        return false;
    }

    public static boolean newCollision(Entity entity, AABB previous, AABB proposed) {
        VoxelShape before = Shapes.create(previous.deflate(EPSILON));
        VoxelShape after = Shapes.create(proposed.deflate(EPSILON));
        for (VoxelShape shape : shapes(entity.level(), proposed, null))
            if (Shapes.joinIsNotEmpty(shape, after, BooleanOp.AND)
                    && !Shapes.joinIsNotEmpty(shape, before, BooleanOp.AND)) return true;
        return false;
    }

    public static boolean supports(Entity entity) {
        for (HouseBodyEntity body : bodies(entity.level(), entity.getBoundingBox().inflate(0.08)))
            if (supports(body, entity.getBoundingBox())) return true;
        return false;
    }

    public static boolean supports(HouseBodyEntity body, AABB feetBox) {
        double inset = Math.min(0.05, (feetBox.maxX - feetBox.minX) * 0.1);
        for (VoxelShape shape : body.worldShapes()) for (AABB part : shape.toAabbs()) {
            if (part.maxY <= feetBox.minY + 0.015 && part.maxY >= feetBox.minY - 0.08
                    && part.maxX > feetBox.minX + inset && part.minX < feetBox.maxX - inset
                    && part.maxZ > feetBox.minZ + inset && part.minZ < feetBox.maxZ - inset) return true;
        }
        return false;
    }

    public static <T> T withoutOwnBody(UUID token, Supplier<T> operation) {
        UUID old = TRANSPORT_IGNORE.get();
        TRANSPORT_IGNORE.set(token);
        try { return operation.get(); }
        finally { if (old == null) TRANSPORT_IGNORE.remove(); else TRANSPORT_IGNORE.set(old); }
    }

    public static String obstruction(Level level, AABB box, Entity mover, Set<BlockPos> ignoredSource, UUID ignoredToken) {
        return sweptObstruction(level, box, Vec3.ZERO, mover, ignoredSource, ignoredToken);
    }

    /** Broad-phase loaded-cell scan followed by continuous collision against each actual shape part. */
    public static String sweptObstruction(Level level, AABB from, Vec3 delta, Entity mover, Set<BlockPos> ignoredSource, UUID ignoredToken) {
        AABB box = sweep(from, delta);
        if (!finite(box) || box.minY < level.getMinBuildHeight() || box.maxY >= level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(box)) return "The house path leaves the world boundary";
        int minX = Mth.floor(box.minX - EPSILON), maxX = Mth.floor(box.maxX + EPSILON);
        int minY = Mth.floor(box.minY - EPSILON), maxY = Mth.floor(box.maxY + EPSILON);
        int minZ = Mth.floor(box.minZ - EPSILON), maxZ = Mth.floor(box.maxZ + EPSILON);
        long visits = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        if (visits > 32768) return "The house movement sweep is too large";
        for (int x = minX >> 4; x <= maxX >> 4; x++) for (int z = minZ >> 4; z <= maxZ >> 4; z++)
            if (!level.hasChunk(x, z)) return "The house path contains an unloaded chunk";
        CollisionContext context = mover == null ? CollisionContext.empty() : CollisionContext.of(mover);
        for (BlockPos position : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
            if (ignoredSource.contains(position)) continue;
            BlockState state = level.getBlockState(position);
            if (state.isAir()) continue;
            AABB cell = new AABB(position);
            if (intersectsSweep(from, delta, cell) && (!state.getFluidState().isEmpty() || SafeGround.hazardous(state)
                    || state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_GATEWAY)))
                return "The house path contains fluid, a hazard, or a portal";
            VoxelShape shape = state.getCollisionShape(level, position, context);
            if (!shape.isEmpty()) for (AABB part : shape.move(position.getX(), position.getY(), position.getZ()).toAabbs())
                if (intersectsSweep(from, delta, part)) return "The house or an occupant cannot fit through that space";
        }
        for (VoxelShape shape : shapes(level, box, ignoredToken)) for (AABB part : shape.toAabbs())
            if (intersectsSweep(from, delta, part)) return "The path intersects another moving house";
        return null;
    }

    public static AABB sweep(AABB box, Vec3 delta) { return box.minmax(box.move(delta)); }
    public static boolean intersectsSweep(AABB from, Vec3 delta, AABB obstacle) {
        AABB a = from.deflate(EPSILON), b = obstacle.deflate(EPSILON);
        double enter = 0, leave = 1;
        double[] lowA = {a.minX, a.minY, a.minZ}, highA = {a.maxX, a.maxY, a.maxZ};
        double[] lowB = {b.minX, b.minY, b.minZ}, highB = {b.maxX, b.maxY, b.maxZ};
        double[] velocity = {delta.x, delta.y, delta.z};
        for (int axis = 0; axis < 3; axis++) {
            double d = velocity[axis];
            if (Math.abs(d) < 1.0E-12) {
                if (highA[axis] <= lowB[axis] || lowA[axis] >= highB[axis]) return false;
            } else {
                double first = (lowB[axis] - highA[axis]) / d;
                double last = (highB[axis] - lowA[axis]) / d;
                if (first > last) { double swap = first; first = last; last = swap; }
                enter = Math.max(enter, first); leave = Math.min(leave, last);
                if (enter >= leave) return false;
            }
        }
        return enter < leave && leave > 0 && enter < 1;
    }
    private static boolean finite(AABB box) {
        return Double.isFinite(box.minX) && Double.isFinite(box.minY) && Double.isFinite(box.minZ)
                && Double.isFinite(box.maxX) && Double.isFinite(box.maxY) && Double.isFinite(box.maxZ);
    }
}
