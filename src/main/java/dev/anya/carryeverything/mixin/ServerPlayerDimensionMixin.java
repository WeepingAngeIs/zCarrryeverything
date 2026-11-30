package dev.anya.carryeverything.mixin;
import dev.anya.carryeverything.portal.CarryPortals;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.RelativeMovement;
import java.util.Set;
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerDimensionMixin {
    @Inject(method="changeDimension",at=@At("HEAD"),cancellable=true)
    private void carryeverything$transaction(DimensionTransition transition,CallbackInfoReturnable<Entity> cir){
        Entity entity=(Entity)(Object)this;
        if(dev.anya.carryeverything.house.HouseController.blockDimensionTravel(entity)||CarryPortals.capture(entity,transition))cir.setReturnValue(entity);
    }
    // This direct overload is also used outside changeDimension (pinned server packet-listener bytecode).
    @Inject(method="teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDFF)V",at=@At("HEAD"),cancellable=true)
    private void carryeverything$houseDirectTravel(ServerLevel destination,double x,double y,double z,float yaw,float pitch,CallbackInfo ci){
        ServerPlayer player=(ServerPlayer)(Object)this;
        if(destination!=player.level()&&dev.anya.carryeverything.house.HouseController.blockDimensionTravel(player))ci.cancel();
    }
    // ServerPlayer overrides Entity's boolean overload and otherwise returns true even if the void overload is denied.
    @Inject(method="teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z",at=@At("HEAD"),cancellable=true)
    private void carryeverything$houseDirectTravelResult(ServerLevel destination,double x,double y,double z,Set<RelativeMovement> relative,float yaw,float pitch,CallbackInfoReturnable<Boolean> cir){
        ServerPlayer player=(ServerPlayer)(Object)this;
        if(destination!=player.level()&&dev.anya.carryeverything.house.HouseController.blockDimensionTravel(player))cir.setReturnValue(false);
    }
}
