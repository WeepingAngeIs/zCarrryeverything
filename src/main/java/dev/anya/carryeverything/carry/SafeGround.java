package dev.anya.carryeverything.carry;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Bounded, dimension-local grounding. No platform creation, block replacement, or hazard immunity. */
public final class SafeGround {
    public static final String RECOVERY_KEY = "carryeverything.recovery";
    private SafeGround() {}

    public static AABB bounds(Entity entity, Vec3 feet) {
        double radius = entity.getBbWidth() / 2.0;
        return new AABB(feet.x - radius, feet.y, feet.z - radius,
                feet.x + radius, feet.y + entity.getBbHeight(), feet.z + radius);
    }

    public static boolean loaded(ServerLevel level, AABB box) {
        int minX = Mth.floor(box.minX) >> 4, maxX = Mth.floor(box.maxX) >> 4;
        int minZ = Mth.floor(box.minZ) >> 4, maxZ = Mth.floor(box.maxZ) >> 4;
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++)
            if (!level.getChunkSource().hasChunk(x, z)) return false;
        return true;
    }

    public static boolean clear(ServerLevel level, Entity entity, Vec3 feet) {
        AABB box = bounds(entity, feet).deflate(0.002);
        if (box.minY < level.getMinBuildHeight() || box.maxY >= level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(box) || !loaded(level, box)) return false;
        if (level.getBlockCollisions(entity, box).iterator().hasNext()) return false;
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            BlockState state = level.getBlockState(pos);
            if (!state.getFluidState().isEmpty() || hazardous(state)) return false;
        }
        return true;
    }

    public static boolean safe(ServerLevel level, Entity entity, Vec3 feet) {
        if (!clear(level, entity, feet)) return false;
        BlockPos below = BlockPos.containing(feet.x, feet.y - 0.05, feet.z);
        BlockState floor = level.getBlockState(below);
        if (hazardous(floor) || !floor.getFluidState().isEmpty()) return false;
        // Use collision geometry (slabs/stairs are supported), not only full blocks.
        double inset = Math.min(0.08, entity.getBbWidth() * 0.15);
        AABB support = bounds(entity, feet).deflate(inset, 0, inset)
                .setMaxY(feet.y + 0.01).setMinY(feet.y - 0.06);
        return level.getBlockCollisions(entity, support).iterator().hasNext();
    }

    /** Check the swept path so a fast moving carrier cannot tunnel a rider through a wall. */
    public static boolean clearSweep(ServerLevel level, Entity entity, Vec3 from, Vec3 to) {
        double distance = from.distanceTo(to);
        if (distance > 16) return false; // Uncoordinated teleports are handled as a safe detach.
        int steps = Math.max(1, (int) Math.ceil(distance / Math.max(0.12, Math.min(0.4, entity.getBbWidth() * 0.4))));
        for (int step = 1; step <= steps; step++) {
            if (!clear(level, entity, from.lerp(to, step / (double) steps))) return false;
        }
        return true;
    }

    public static boolean hazardous(BlockState state) {
        return state.is(BlockTags.FIRE) || state.is(Blocks.LAVA) || state.is(Blocks.CACTUS)
                || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.WITHER_ROSE) || state.is(Blocks.POWDER_SNOW)
                || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE);
    }

    public static Optional<Vec3> find(ServerLevel level, Entity entity, Vec3 near, int radius, int vertical) {
        if (safe(level, entity, near)) return Optional.of(near);
        BlockPos origin = BlockPos.containing(near);
        for (int r = 0; r <= radius; r++) {
            for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                for (int d = 0; d <= vertical; d++) {
                    for (int sign = 0; sign < (d == 0 ? 1 : 2); sign++) {
                        int dy = sign == 0 ? -d : d;
                        double x = origin.getX() + dx + 0.5, z = origin.getZ() + dz + 0.5;
                        int y = origin.getY() + dy;
                        BlockPos floorPos = BlockPos.containing(x, y - 0.01, z);
                        if (!level.hasChunkAt(floorPos)) continue;
                        var shape = level.getBlockState(floorPos).getCollisionShape(level, floorPos);
                        double feetY = shape.isEmpty() ? y : floorPos.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
                        Vec3 candidate = new Vec3(x, feetY, z);
                        if (safe(level, entity, candidate)) return Optional.of(candidate);
                    }
                }
            }
        }
        return Optional.empty();
    }

    public static void remember(Entity entity, ServerLevel level, Vec3 feet) {
        CompoundTag tag = new CompoundTag();
        tag.putString("dimension", level.dimension().location().toString());
        tag.putDouble("x", feet.x); tag.putDouble("y", feet.y); tag.putDouble("z", feet.z);
        entity.getPersistentData().put(RECOVERY_KEY, tag);
    }

    public static Optional<Vec3> remembered(Entity entity, ServerLevel level) {
        CompoundTag data = entity.getPersistentData();
        if (!data.contains(RECOVERY_KEY, 10)) return Optional.empty();
        CompoundTag tag = data.getCompound(RECOVERY_KEY);
        if (!tag.getString("dimension").equals(level.dimension().location().toString())) return Optional.empty();
        Vec3 point = new Vec3(tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z"));
        if (!Double.isFinite(point.x + point.y + point.z)) return Optional.empty();
        return Optional.of(point);
    }

    /** Local recovery first; a previously recorded safe site is the deterministic second choice. */
    public static Optional<Vec3> recoveryLocation(ServerLevel level, Entity entity, Vec3 near) {
        Optional<Vec3> local = find(level, entity, near, 8, 12);
        if (local.isPresent()) return local;
        Optional<Vec3> saved = remembered(entity, level);
        if (saved.isPresent()) {
            // This is a known prior location, never arbitrary exploratory chunk generation.
            BlockPos pos = BlockPos.containing(saved.get());
            level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
            Optional<Vec3> result = find(level, entity, saved.get(), 8, 16);
            if (result.isPresent()) return result;
        }
        BlockPos spawn = level.getSharedSpawnPos();
        level.getChunk(spawn.getX() >> 4, spawn.getZ() >> 4);
        return find(level, entity, Vec3.atBottomCenterOf(spawn), 16, 32);
    }

    public static boolean ground(Entity entity, Vec3 near) {
        if (!(entity.level() instanceof ServerLevel level)) return false;
        Optional<Vec3> target = recoveryLocation(level, entity, near);
        if (target.isEmpty()) return false;
        move(entity, target.get());
        entity.getPersistentData().remove(RECOVERY_KEY);
        return true;
    }

    public static void move(Entity entity, Vec3 position) {
        entity.setDeltaMovement(Vec3.ZERO);
        entity.fallDistance = 0;
        entity.setOnGround(true);
        entity.setShiftKeyDown(false);
        entity.setPose(Pose.STANDING);
        if (entity instanceof ServerPlayer player) {
            player.connection.teleport(position.x, position.y, position.z, player.getYRot(), player.getXRot());
        } else entity.teleportTo(position.x, position.y, position.z);
    }

    /**
     * Correct a moving carrier without applying dismount/recovery posture changes.
     * Rotation is restored before the player teleport packet is sent, so the client
     * and server agree on the orientation whose carried geometry passed clearance.
     */
    public static void correctPosition(Entity entity, Vec3 position, float yaw, float pitch) {
        Pose pose = entity.getPose();
        boolean shifting = entity.isShiftKeyDown(), onGround = entity.onGround();
        float fallDistance = entity.fallDistance;
        entity.setYRot(yaw);
        entity.setXRot(pitch);
        entity.setDeltaMovement(Vec3.ZERO);
        if (entity instanceof ServerPlayer player) {
            player.connection.teleport(position.x, position.y, position.z, yaw, pitch);
        } else entity.teleportTo(position.x, position.y, position.z);
        // Keep this contract even if another mod changes posture during teleport.
        if (entity.getPose() != pose) entity.setPose(pose);
        if (entity.isShiftKeyDown() != shifting) entity.setShiftKeyDown(shifting);
        if (entity.onGround() != onGround) entity.setOnGround(onGround);
        entity.fallDistance = fallDistance;
    }
}
