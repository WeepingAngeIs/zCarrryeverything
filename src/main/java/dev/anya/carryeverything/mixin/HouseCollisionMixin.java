package dev.anya.carryeverything.mixin;

import dev.anya.carryeverything.house.HouseCollisions;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public abstract class HouseCollisionMixin {
    @Inject(method = "collectColliders", at = @At("RETURN"), cancellable = true)
    private static void carryeverything$houseShapes(Entity entity, Level level, List<VoxelShape> entityCollisions,
                                                    AABB query, CallbackInfoReturnable<List<VoxelShape>> result) {
        result.setReturnValue(HouseCollisions.append(entity, level, query, result.getReturnValue()));
    }
}
