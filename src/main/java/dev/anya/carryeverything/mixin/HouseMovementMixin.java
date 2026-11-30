package dev.anya.carryeverything.mixin;

import dev.anya.carryeverything.house.HouseCollisions;
import dev.anya.carryeverything.house.network.HouseNetwork;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class HouseMovementMixin {
    @Shadow public ServerPlayer player;

    @ModifyVariable(method = "handleMovePlayer", argsOnly = true, ordinal = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V", shift = At.Shift.AFTER))
    private ServerboundMovePlayerPacket carryeverything$houseFrame(ServerboundMovePlayerPacket packet) {
        return HouseNetwork.rebase(player, packet);
    }

    @Inject(method = "isPlayerCollidingWithAnythingNew", at = @At("RETURN"), cancellable = true)
    private void carryeverything$rejectNewHouseCollision(LevelReader level, AABB previous, double x, double y, double z,
                                                         CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValue()) return;
        AABB proposed = player.getBoundingBox().move(x - player.getX(), y - player.getY(), z - player.getZ());
        if (HouseCollisions.newCollision(player, previous, proposed)) result.setReturnValue(true);
    }
}
