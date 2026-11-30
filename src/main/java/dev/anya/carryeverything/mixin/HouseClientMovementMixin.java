package dev.anya.carryeverything.mixin;

import dev.anya.carryeverything.house.client.HouseClient;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class HouseClientMovementMixin {
    @Inject(method = "send", at = @At("HEAD"))
    private void carryeverything$beforeNativeMovement(Packet<?> packet, CallbackInfo callback) {
        HouseClient.beforeNativeMovement(packet);
    }
}
