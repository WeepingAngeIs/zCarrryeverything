package dev.anya.carryeverything.mixin;
import dev.anya.carryeverything.house.PlacementLedger;
import dev.anya.carryeverything.block.CustodyReservations;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(Level.class)
public abstract class LevelPlacementMixin {
    // Invalidate at entry, even when a mutation later fails: losing provenance is safe; inventing it is not.
    @Inject(method="setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",at=@At("HEAD"),cancellable=true)
    private void carryeverything$invalidateOldPlacement(BlockPos pos,BlockState state,int flags,int recursion,CallbackInfoReturnable<Boolean> cir){
        if((Object)this instanceof ServerLevel level){
            if(!CustodyReservations.mayMutate(level,pos)){cir.setReturnValue(false);return;}
            PlacementLedger.changed(level,pos,level.getBlockState(pos),state);
        }
    }
}
