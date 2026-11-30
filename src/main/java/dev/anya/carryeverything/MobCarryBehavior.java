package dev.anya.carryeverything;

import dev.anya.carryeverything.block.ClaimProtection;
import dev.anya.carryeverything.carry.CarryManager;
import dev.anya.carryeverything.carry.SeatSlot;
import java.util.LinkedHashSet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Mob;
import net.neoforged.fml.ModList;

/** Occasional, bounded optional behavior. Never automatically seats players or takes owned animals. */
public final class MobCarryBehavior {
    private MobCarryBehavior() {}
    public static void tick(MinecraftServer server) {
        if(!CarryConfig.MOBS.get() || server.getTickCount()%CarryConfig.MOB_INTERVAL.get()!=0) return;
        var providers=new LinkedHashSet<>(ClaimProtection.KNOWN_CLAIM_MODS); providers.addAll(CarryConfig.strings(CarryConfig.CLAIM_MODS));
        if(providers.stream().anyMatch(id->ModList.get().isLoaded(id)))return;
        var manager=CarryManager.get(server);
        int remaining=CarryConfig.MOB_BUDGET.get();
        for(var player:server.getPlayerList().getPlayers()) {
            var level=player.serverLevel();
            var candidates=level.getEntitiesOfClass(Mob.class,player.getBoundingBox().inflate(12),m->m.isAlive()&&!m.isNoAi()&&manager.eligible(m).success());
            int considered=0;
            for(var carrier:candidates) {
                if(++considered>32 || remaining<=0)break;
                if(carrier.getRandom().nextInt(10)!=0)continue;
                for(var rider:candidates) {
                    if(rider==carrier || rider.getType()!=carrier.getType() || rider.distanceToSqr(carrier)>4)continue;
                    SeatSlot slot=manager.childInSlot(carrier,SeatSlot.HEAD)==null?SeatSlot.HEAD:SeatSlot.HAND;
                    if(manager.tryAttachMob(carrier,rider,slot).success()){remaining--;break;}
                }
            }
            if(remaining<=0)break;
        }
    }
}
