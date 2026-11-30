package dev.anya.carryeverything.block;

import dev.anya.carryeverything.house.PlacementLedger;
import java.io.IOException;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Narrow shared validation facade. Exact payloads never leave the block custody package. */
public final class BlockMoveSnapshots {
    static final int MAX_CELL_BYTES = 262144;
    // Exact classes, not instanceof: a subclass may add ticking, remote links,
    // coupled destruction or other mechanics that a dormant view cannot own.
    // Basic carry deliberately keeps its separately tested, broader policy.
    private static final Set<String> STABLE_HOUSE_CLASSES = Set.of(
            "net.minecraft.world.level.block.Block", "net.minecraft.world.level.block.RotatedPillarBlock",
            "net.minecraft.world.level.block.SlabBlock", "net.minecraft.world.level.block.StairBlock",
            "net.minecraft.world.level.block.GlassBlock", "net.minecraft.world.level.block.StainedGlassBlock",
            "net.minecraft.world.level.block.HalfTransparentBlock", "net.minecraft.world.level.block.TintedGlassBlock",
            "net.minecraft.world.level.block.IronBarsBlock", "net.minecraft.world.level.block.StainedGlassPaneBlock",
            "net.minecraft.world.level.block.GlazedTerracottaBlock",
            "net.minecraft.world.level.block.ChestBlock", "net.minecraft.world.level.block.BarrelBlock",
            "net.minecraft.world.level.block.ShulkerBoxBlock", "net.minecraft.world.level.block.FurnaceBlock",
            "net.minecraft.world.level.block.BlastFurnaceBlock", "net.minecraft.world.level.block.SmokerBlock",
            "net.minecraft.world.level.block.HopperBlock", "net.minecraft.world.level.block.DispenserBlock",
            "net.minecraft.world.level.block.DropperBlock", "net.minecraft.world.level.block.BrewingStandBlock",
            "net.minecraft.world.level.block.SpawnerBlock");
    private BlockMoveSnapshots() {}

    static final class Snapshot {
        final BlockPos source;
        final UUID placer;
        final BlockState state;
        final CompoundTag encodedState;
        final CompoundTag data;
        Snapshot(BlockPos source, UUID placer, BlockState state, CompoundTag data) {
            this.source = source.immutable(); this.placer = placer; this.state = state;
            this.encodedState = NbtUtils.writeBlockState(state); this.data = data.copy();
        }
    }

    /** Source safety for scanners; positive provenance and claim membership are mandatory. */
    public static String sourceDenial(ServerPlayer actor, ServerLevel level, BlockPos pos, Direction face) {
        if (actor.level() != level || !level.hasChunkAt(pos)) return "The source is not in your loaded dimension.";
        String reserved = CustodyReservations.denial(level, pos);
        if (reserved != null) return reserved;
        BlockState state = level.getBlockState(pos);
        String mechanics = mechanicsDenial(state);
        if (mechanics != null) return mechanics;
        if (level.getBlockTicks().hasScheduledTick(pos, state.getBlock())
                || level.getBlockTicks().willTickThisTick(pos, state.getBlock())
                || level.getFluidTicks().hasScheduledTick(pos, state.getFluidState().getType())
                || level.getFluidTicks().willTickThisTick(pos, state.getFluidState().getType()))
            return "A pending block or fluid tick cannot be transferred by the house prototype.";
        String denied = BlockCarryService.blockDenial(actor, level, pos, state);
        if (denied != null) return denied;
        UUID placer = PlacementLedger.owner(level, pos);
        if (!actor.getUUID().equals(placer)) return "This house cell has unknown or another player's placement provenance: " + pos.toShortString();
        if (!ClaimProtection.hasAuthorizedClaim(actor, level, pos, BlockCarryService.rules().claimModIds()))
            return "Every selected house cell must be inside a supported claim you are authorized to edit: " + pos.toShortString();
        return BlockProtection.check(actor, level, pos, face, state, CarryBlockPermissionEvent.Operation.PICKUP,
                BlockCarryService.rules().claimModIds());
    }

    static Snapshot capture(ServerPlayer actor, ServerLevel level, BlockPos pos, Direction face) throws IOException {
        String denied = sourceDenial(actor, level, pos, face);
        if (denied != null) throw new IOException(denied);
        CompoundTag data = BlockCarryService.snapshotData(level, pos);
        if (BlockCarryService.serializedSize(data) > MAX_CELL_BYTES) throw new IOException("A selected block entity exceeds the safe data limit.");
        return new Snapshot(pos, PlacementLedger.owner(level, pos), level.getBlockState(pos), data);
    }

    static boolean unchanged(ServerLevel level, Snapshot snapshot) {
        return level.hasChunkAt(snapshot.source) && level.getBlockState(snapshot.source).equals(snapshot.state)
                && snapshot.placer.equals(PlacementLedger.owner(level, snapshot.source))
                && BlockCarryService.stablePickupData(snapshot.data).equals(
                        BlockCarryService.stablePickupData(BlockCarryService.snapshotData(level, snapshot.source)));
    }

    static String storedDenial(ServerPlayer actor, ServerLevel level, BlockPos position, BlockState state) {
        String immutable = BlockCarryService.immutableDenial(level, position, state);
        if (immutable != null) return immutable;
        String mechanics = mechanicsDenial(state);
        if (mechanics != null) return mechanics;
        if (CustodyReservations.isMarker(state)) return "A custody reservation cannot be moved as house material.";
        if (BlockCarryService.matches(state, BlockCarryService.rules().deniedBlocks())
                || state.is(TagKey.create(Registries.BLOCK, ResourceLocation.parse("carryeverything:denied_blocks"))))
            return "A stored house cell is excluded by the current server rules.";
        if (!BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("minecraft")
                && !BlockCarryService.rules().allowModdedPlainBlocks()
                && !BlockCarryService.matches(state, BlockCarryService.rules().allowedBlocks())
                && !state.is(TagKey.create(Registries.BLOCK, ResourceLocation.parse("carryeverything:allowed_blocks"))))
            return "A stored modded house cell no longer has a server allow entry.";
        if (state.is(Blocks.SPAWNER)) {
            if (!actor.isCreative()) return "Spawner house custody requires Creative for every move, placement and recovery.";
            String chain = dev.anya.carryeverything.CarryPolicies.spawnerTransportDenial(actor);
            if (chain != null) return chain;
        }
        return null;
    }

    private static String mechanicsDenial(BlockState state) {
        if (!STABLE_HOUSE_CLASSES.contains(state.getBlock().getClass().getName()) || state.isRandomlyTicking())
            return "This block needs an unsupported ticking or coupled house mechanic; leave it in the world.";
        if (!dev.anya.carryeverything.house.HouseBodyEntity.canRenderState(state))
            return "The house prototype cannot safely display this block's moving state.";
        return null;
    }

    static CompoundTag data(ServerLevel level, BlockPos pos) { return BlockCarryService.snapshotData(level, pos); }
    static BlockState state(ServerLevel level, CompoundTag state) { return BlockCarryService.decodeState(level, state); }
    static void restore(ServerLevel level, BlockPos pos, CompoundTag data) { BlockCarryService.restoreData(level, pos, data); }
    static boolean matchesRestored(ServerLevel level, BlockPos pos, CompoundTag data) {
        return data(level, pos).equals(BlockCarryService.relocatedData(data, pos));
    }
}
