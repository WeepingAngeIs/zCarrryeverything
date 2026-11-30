package dev.anya.carryeverything.mixin;
import dev.anya.carryeverything.portal.CarryPortals;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.RelativeMovement;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(Entity.class)
public abstract class EntityDimensionMixin {
    @Inject(method="changeDimension",at=@At("HEAD"),cancellable=true)
    private void carryeverything$transaction(DimensionTransition transition,CallbackInfoReturnable<Entity> cir){
        Entity entity=(Entity)(Object)this;
        if(dev.anya.carryeverything.house.HouseController.blockDimensionTravel(entity)||CarryPortals.capture(entity,transition))cir.setReturnValue(entity);
    }
    @Inject(method="teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z",at=@At("HEAD"),cancellable=true)
    private void carryeverything$houseDirectTravel(ServerLevel destination,double x,double y,double z,Set<RelativeMovement> relative,float yaw,float pitch,CallbackInfoReturnable<Boolean> cir){
        Entity entity=(Entity)(Object)this;
        if(destination!=entity.level()&&dev.anya.carryeverything.house.HouseController.blockDimensionTravel(entity))cir.setReturnValue(false);
    }
}
