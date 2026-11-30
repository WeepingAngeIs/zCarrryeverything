package dev.anya.carryeverything.mixin;

import dev.anya.carryeverything.house.HouseCollisions;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class HouseFloatingMixin {
    @Inject(method = "noBlocksAround", at = @At("RETURN"), cancellable = true)
    private void carryeverything$actualHouseFloor(Entity entity, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValue() && HouseCollisions.supports(entity)) result.setReturnValue(false);
    }
}
