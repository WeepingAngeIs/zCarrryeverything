package dev.anya.carryeverything.mixin;

import dev.anya.carryeverything.carry.CarrySeatEntity;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Preserve vanilla pushing except between members of the same carry tree. */
@Mixin(Entity.class)
public abstract class CarryPushMixin {
    @Inject(method = "push(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"), cancellable = true)
    private void carryeverything$noInternalCarryPush(Entity other, CallbackInfo callback) {
        if (CarrySeatEntity.sharesCarryTree((Entity) (Object) this, other)) callback.cancel();
    }
}
