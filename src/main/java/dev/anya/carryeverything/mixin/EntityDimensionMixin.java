package dev.anya.carryeverything.mixin;
import dev.anya.carryeverything.portal.CarryPortals;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(Entity.class)
public abstract class EntityDimensionMixin {
    @Inject(method="changeDimension",at=@At("HEAD"),cancellable=true)
    private void carryeverything$transaction(DimensionTransition transition,CallbackInfoReturnable<Entity> cir){
        Entity entity=(Entity)(Object)this;
        if(CarryPortals.capture(entity,transition))cir.setReturnValue(entity);
    }
}
