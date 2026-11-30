package dev.anya.carryeverything;
import dev.anya.carryeverything.carry.CarryManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
public final class CarryPolicies {
    private CarryPolicies(){}
    public static String spawnerTransportDenial(LivingEntity holder){
        if(!(holder.level() instanceof net.minecraft.server.level.ServerLevel level))return "Spawner movement is server-authoritative.";
        var manager=CarryManager.get(level.getServer());LivingEntity current=holder;
        for(int depth=0;current!=null&&depth<=100;depth++){
            if(!(current instanceof ServerPlayer p)||!p.isCreative())return "Every player transporting a spawner, including its carriers, must be in Creative.";
            var parent=manager.carrierOf(current);if(parent==null)return null;
            current=manager.entity(parent);if(current==null)return "The spawner carrier could not be verified.";
        }
        return "The spawner carry chain could not be verified.";
    }
}
