package dev.anya.carryeverything;

import dev.anya.carryeverything.block.BlockCarryService;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;

/** A non-solid vanilla block display is visual only; the durable custody record owns the block. */
public final class CarryBlockVisuals {
    private static final Map<UUID,Display.BlockDisplay> DISPLAYS=new HashMap<>();
    private static final Map<UUID,Integer> STATES=new HashMap<>();
    private CarryBlockVisuals(){}
    public static void tick(MinecraftServer server) {
        for(ServerPlayer p:server.getPlayerList().getPlayers()) {
            if(BlockCarryService.hasSpawner(p)&&!p.isCreative()){remove(p);continue;}
            var state=BlockCarryService.heldState(p);
            if(state.isEmpty()){remove(p);continue;}
            double yaw=Math.toRadians(p.getYRot());
            Vec3 position=p.position().add(-Math.sin(yaw)*0.85-0.5,Math.max(0.1,p.getBbHeight()*0.4),Math.cos(yaw)*0.85-0.5);
            int stateId=net.minecraft.world.level.block.Block.getId(state.get());
            Display.BlockDisplay display=DISPLAYS.get(p.getUUID());
            if(display==null||display.isRemoved()||display.level()!=p.level()||STATES.getOrDefault(p.getUUID(),-1)!=stateId) {
                remove(p);
                display=new Display.BlockDisplay(EntityType.BLOCK_DISPLAY,p.serverLevel());
                CompoundTag data=new CompoundTag();
                data.put("block_state",NbtUtils.writeBlockState(state.get()));
                data.putInt("teleport_duration",1);
                data.putBoolean("Invulnerable",true);
                display.load(data);
                display.addTag("carryeverything_ephemeral_display");
                display.setNoGravity(true);
                display.setPos(position);
                if(!p.serverLevel().addFreshEntity(display))continue;
                DISPLAYS.put(p.getUUID(),display);
                STATES.put(p.getUUID(),stateId);
            }
            display.setPos(position);
        }
    }
    public static void remove(ServerPlayer p){var d=DISPLAYS.remove(p.getUUID());STATES.remove(p.getUUID());if(d!=null)d.discard();}
    public static void clear(MinecraftServer server){for(var p:server.getPlayerList().getPlayers())remove(p);}
}
