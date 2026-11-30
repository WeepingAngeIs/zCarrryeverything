package dev.anya.carryeverything.block;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/** Shared source/destination authorization used by basic blocks and future region prototypes. */
public final class BlockProtection {
    private static final ThreadLocal<Boolean> PROBING = ThreadLocal.withInitial(() -> false);
    private BlockProtection() {}

    /** Interaction listeners must return without acting while a protection probe is being posted. */
    public static boolean isProbing() { return PROBING.get(); }

    public static String check(ServerPlayer player, ServerLevel level, BlockPos pos, Direction face,
                               BlockState movingState, CarryBlockPermissionEvent.Operation operation,
                               List<String> claimModIds) {
        if (!level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos) || level.isOutsideBuildHeight(pos))
            return "That position is outside the loaded, permitted world.";
        if (!player.isAlive() || player.isSpectator() || !player.getAbilities().mayBuild)
            return "Your current game mode cannot move blocks.";
        if (player.level() != level || !level.mayInteract(player, pos)
                || player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer()))
            return "Normal world or adventure protections deny this move.";
        ItemStack permissionStack = operation == CarryBlockPermissionEvent.Operation.PLACE
                ? new ItemStack(movingState.getBlock().asItem()) : player.getMainHandItem();
        if (!player.mayUseItemAt(pos, face, permissionStack)) return "You may not use an item at that position.";
        String claim = ClaimProtection.denial(player, level, pos, operation, claimModIds);
        if (claim != null) return claim;
        boolean wasProbing = PROBING.get();
        PROBING.set(true);
        try {
            // A command or delayed completion cannot bypass a plugin that guards right-clicks only.
            var interaction = new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, pos,
                    new BlockHitResult(Vec3.atCenterOf(pos), face, pos, false));
            NeoForge.EVENT_BUS.post(interaction);
            if (interaction.isCanceled() || interaction.getUseBlock() == TriState.FALSE || interaction.getUseItem() == TriState.FALSE)
                return "Interaction protection denied this block move.";
            var custom = new CarryBlockPermissionEvent(player, level, pos, movingState, operation);
            if (NeoForge.EVENT_BUS.post(custom).isCanceled()) return "Block movement protection denied this move.";
            if (operation == CarryBlockPermissionEvent.Operation.PICKUP) {
                if (!player.getMainHandItem().isEmpty()
                        && !player.getMainHandItem().getItem().canAttackBlock(movingState, level, pos, player))
                    return "The selected item cannot break that block.";
                if (CommonHooks.fireBlockBreak(level, player.gameMode.getGameModeForPlayer(), player, pos, movingState).isCanceled())
                    return "Block break protection denied this pickup.";
            } else {
                // The event exposes the intended state even before its world mutation.
                BlockSnapshot before = BlockSnapshot.create(level.dimension(), level, pos);
                var event = new PreviewPlaceEvent(before, level.getBlockState(pos.relative(face.getOpposite())), player, movingState);
                if (NeoForge.EVENT_BUS.post(event).isCanceled()) return "Block placement protection denied this placement.";
            }
        } catch (RuntimeException ex) {
            return "A protection check failed; the block was left in custody or in the world.";
        } finally {
            PROBING.set(wasProbing);
        }
        return null;
    }

    private static final class PreviewPlaceEvent extends BlockEvent.EntityPlaceEvent {
        private final BlockState intended;
        PreviewPlaceEvent(BlockSnapshot before, BlockState against, ServerPlayer player, BlockState intended) {
            super(before, against, player);
            this.intended = intended;
        }
        @Override public BlockState getState() { return intended == null ? super.getState() : intended; }
        @Override public BlockState getPlacedBlock() { return intended == null ? super.getPlacedBlock() : intended; }
    }
}
