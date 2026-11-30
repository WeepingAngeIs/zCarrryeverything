package dev.anya.carryeverything.portal;

import dev.anya.carryeverything.CarryConfig;
import dev.anya.carryeverything.CarryEverything;
import dev.anya.carryeverything.CarryInteractions;
import dev.anya.carryeverything.block.BlockCarryService;
import dev.anya.carryeverything.block.CarryBlockPermissionEvent;
import dev.anya.carryeverything.block.ClaimProtection;
import dev.anya.carryeverything.carry.CarryGraph;
import dev.anya.carryeverything.carry.CarryManager;
import dev.anya.carryeverything.carry.SafeGround;
import dev.anya.carryeverything.carry.SeatSlot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;

/** Coordinates the actual vanilla portal destination; no guessed Nether coordinate teleport. */
public final class CarryPortals {
    private static final String MARKER="carryeverything.portal_recovery";
    private record Pending(UUID root,DimensionTransition transition,CarryManager.TreeSnapshot snapshot){}
    private record Origin(ServerLevel level,Vec3 position,float yaw,float pitch){}
    private static final Map<MinecraftServer,Map<UUID,Pending>> QUEUED=new WeakHashMap<>();
    private static final ThreadLocal<Boolean> INTERNAL=ThreadLocal.withInitial(()->false);
    private CarryPortals(){}

    /** Invoked from both Entity and ServerPlayer before a real changeDimension operation. */
    public static boolean capture(Entity entity,DimensionTransition transition){
        if(INTERNAL.get() || !(entity instanceof LivingEntity living) || !(entity.level() instanceof ServerLevel level))return false;
        var manager=CarryManager.get(level.getServer());
        if(!manager.hasChildren(entity)&&!manager.isCarried(entity))return false;
        if(manager.isCarried(entity)) {
            // A direct teleport of one seated rider is not a whole-root portal trip.
            manager.detachAffected(entity,true);
            return entity.isPassenger();
        }
        var snapshot=manager.snapshot(entity);
        QUEUED.computeIfAbsent(level.getServer(),s->new LinkedHashMap<>()).putIfAbsent(entity.getUUID(),new Pending(entity.getUUID(),transition,snapshot));
        living.setPortalCooldown();
        return true;
    }

    public static void tick(MinecraftServer server){
        var queue=QUEUED.get(server);if(queue==null||queue.isEmpty())return;
        var pending=new ArrayList<>(queue.values());queue.clear();
        for(var p:pending)transfer(server,p);
    }

    private static void transfer(MinecraftServer server,Pending task){
        var manager=CarryManager.get(server);var snapshot=task.snapshot();
        LivingEntity root=manager.entity(task.root());if(root==null)return;
        if(!manager.snapshot(root).edges().equals(snapshot.edges())){manager.dropChildren(root,true);tell(root,"The carry tree changed before travel; everyone was safely detached.");return;}
        ServerLevel destination=task.transition().newLevel();
        if(!((root.level().dimension()==Level.OVERWORLD&&destination.dimension()==Level.NETHER)
                ||(root.level().dimension()==Level.NETHER&&destination.dimension()==Level.OVERWORLD))){
            manager.dropChildren(root,true);tell(root,"Carry trees currently support Overworld/Nether portals only. Riders were safely grounded.");return;
        }
        var members=new LinkedHashMap<UUID,LivingEntity>();
        var origins=new LinkedHashMap<UUID,Origin>();
        String denial=null;
        for(UUID id:snapshot.nodes()){
            LivingEntity e=manager.entity(id);
            if(e==null||!e.isAlive()||e.level()!=root.level()){denial="A rider became unavailable.";break;}
            if(!manager.eligible(e).success()){denial=manager.eligible(e).message();break;}
            if(e instanceof ServerPlayer p&&BlockCarryService.hasSpawner(p)&&!p.isCreative()){denial="Only Creative players may move a spawner.";break;}
            if(!CommonHooks.onTravelToDimension(e,destination.dimension())){denial="A destination or travel protection refused a rider.";break;}
            members.put(id,e);origins.put(id,new Origin((ServerLevel)e.level(),e.position(),e.getYRot(),e.getXRot()));
        }
        Map<UUID,Vec3> target=denial==null?findDestination(task,members,destination):null;
        if(denial==null&&target==null)denial="There is no loaded, clear landing area for the complete carry tree.";
        if(denial==null)for(var e:members.values()){
            ServerPlayer actor=e instanceof ServerPlayer p?p:root instanceof ServerPlayer p?p:null;
            if(actor!=null){String d=ClaimProtection.denial(actor,destination,BlockPos.containing(target.get(e.getUUID())),CarryBlockPermissionEvent.Operation.ENTITY_INTERACT,CarryConfig.strings(CarryConfig.CLAIM_MODS));if(d!=null){denial=d;break;}}
            else if(hasClaimProvider()){denial="Mob tree travel needs a verified claim adapter.";break;}
        }
        if(denial!=null){manager.dropChildren(root,true);tell(root,"Travel stopped: "+denial);return;}
        try{
            // Save a recovery marker before changing any vehicle or dimension. Vanilla saves the marker with each entity.
            for(var e:members.values())mark(e,origins.get(e.getUUID()));
            server.getPlayerList().saveAll();
            manager.suspendTree(root);
            INTERNAL.set(true);
            for(var entry:new ArrayList<>(members.entrySet())){
                LivingEntity e=entry.getValue();Vec3 pos=target.get(entry.getKey());
                float yaw=e==root?task.transition().yRot():e.getYRot();
                Entity moved=e.changeDimension(new DimensionTransition(destination,pos,Vec3.ZERO,yaw,e.getXRot(),DimensionTransition.DO_NOTHING));
                if(!(moved instanceof LivingEntity replacement)||replacement.level()!=destination)throw new IllegalStateException("Travel was interrupted for "+entry.getKey());
                members.put(entry.getKey(),replacement);replacement.setPortalCooldown();replacement.fallDistance=0;
            }
            INTERNAL.set(false);
            var rebuilt=manager.restoreTree(snapshot,members);
            if(!rebuilt.success())throw new IllegalStateException(rebuilt.message());
            for(var e:members.values()){
                var ground=SafeGround.find(destination,e,target.get(snapshot.rootId()),8,16);
                if(ground.isEmpty())throw new IllegalStateException("No recovery ground for transferred rider "+e.getUUID());
                SafeGround.remember(e,destination,ground.get());
            }
            Entity arrivedRoot=members.get(snapshot.rootId());
            task.transition().postDimensionTransition().onTransition(arrivedRoot);
            for(var e:members.values())e.getPersistentData().remove(MARKER);
            tell(arrivedRoot,"Carry tree arrived together. /carry drop to put riders down.");
        }catch(RuntimeException ex){
            CarryEverything.LOGGER.warn("Carry portal transaction aborted; grounding the original members",ex);
            INTERNAL.set(true);
            int unresolved=0;
            for(var entry:new ArrayList<>(members.entrySet())){
                try {
                    LivingEntity e=manager.entity(entry.getKey());
                    if(e==null||e.isRemoved()){unresolved++;continue;}
                    members.put(entry.getKey(),e);Origin origin=origins.get(entry.getKey());
                    manager.detachAffected(e,false);
                    if(e.level()!=origin.level()){
                        Entity returned=e.changeDimension(new DimensionTransition(origin.level(),origin.position(),Vec3.ZERO,origin.yaw(),origin.pitch(),DimensionTransition.DO_NOTHING));
                        if(returned instanceof LivingEntity replacement){e=replacement;members.put(entry.getKey(),e);}
                    }
                    // A third-party rollback veto never forces an unsafe teleport. Recover in the entity's actual dimension.
                    if(SafeGround.ground(e,e.level()==origin.level()?origin.position():e.position()))e.getPersistentData().remove(MARKER);
                    else unresolved++;
                    e.setPortalCooldown();
                }catch(RuntimeException recoveryFailure){
                    unresolved++;
                    CarryEverything.LOGGER.error("Portal recovery remains pending for {}; continuing with the other riders",entry.getKey(),recoveryFailure);
                }
            }
            tell(members.get(snapshot.rootId()),"Travel was interrupted. Seating cleared; pending recovery: "+unresolved+". See the server log for details.");
        }finally{INTERNAL.set(false);manager.endSuspension(snapshot);}
    }

    private static Map<UUID,Vec3> findDestination(Pending pending,Map<UUID,LivingEntity> members,ServerLevel level){
        LivingEntity root=members.get(pending.root());Vec3 initial=pending.transition().pos();
        for(int radius=0;radius<=12;radius++)for(int x=-radius;x<=radius;x++)for(int z=-radius;z<=radius;z++){
            if(Math.max(Math.abs(x),Math.abs(z))!=radius)continue;
            Vec3 near=initial.add(x,0,z);
            var ground=SafeGround.find(level,root,near,0,16);if(ground.isEmpty())continue;
            var positions=new LinkedHashMap<UUID,Vec3>();positions.put(root.getUUID(),ground.get());boolean fits=true;
            for(CarryGraph.Edge edge:pending.snapshot().edges()){
                LivingEntity carrier=members.get(edge.carrier()),rider=members.get(edge.rider());
                if(carrier==null||rider==null||!positions.containsKey(edge.carrier())){fits=false;break;}
                Vec3 pos=seatPosition(carrier,rider,edge.slot(),positions.get(edge.carrier()),carrier==root?pending.transition().yRot():carrier.getYRot());
                if(!SafeGround.clear(level,rider,pos)){fits=false;break;}positions.put(edge.rider(),pos);
            }
            if(fits)return positions;
        }
        return null;
    }
    private static Vec3 seatPosition(LivingEntity carrier,LivingEntity rider,SeatSlot slot,Vec3 base,float yaw){
        double angle=Math.toRadians(yaw);double sx=Math.cos(angle),sz=Math.sin(angle),fx=-sz,fz=sx;
        if(slot==SeatSlot.HEAD)return base.add(0,carrier.getBbHeight()+0.04,0);
        if(slot==SeatSlot.HAND){double f=(carrier.getBbWidth()+rider.getBbWidth())*0.5+0.20;return base.add(fx*f,Math.max(0.08,carrier.getBbHeight()*0.30-rider.getBbHeight()*0.20),fz*f);}
        double side=(carrier.getBbWidth()+rider.getBbWidth())*0.5+0.08;if(slot==SeatSlot.LEFT_SHOULDER)side=-side;return base.add(sx*side,carrier.getBbHeight()*0.63,sz*side);
    }
    private static boolean hasClaimProvider(){var ids=new java.util.HashSet<>(ClaimProtection.KNOWN_CLAIM_MODS);ids.addAll(CarryConfig.strings(CarryConfig.CLAIM_MODS));return ids.stream().anyMatch(id->net.neoforged.fml.ModList.get().isLoaded(id));}
    private static void mark(Entity entity,Origin origin){CompoundTag t=new CompoundTag();t.putString("dimension",origin.level().dimension().location().toString());t.putDouble("x",origin.position().x);t.putDouble("y",origin.position().y);t.putDouble("z",origin.position().z);entity.getPersistentData().put(MARKER,t);}
    public static void recover(Entity entity){
        if(!(entity.level() instanceof ServerLevel)||!entity.getPersistentData().contains(MARKER,10))return;
        // On interrupted server restart, trust the actual loaded dimension and ground there; never clone or recreate a rider.
        if(entity.isPassenger())entity.stopRiding();
        if(!entity.isPassenger()&&SafeGround.ground(entity,entity.position()))entity.getPersistentData().remove(MARKER);
    }
    public static void cancelFor(ServerPlayer player){var q=QUEUED.get(player.server);if(q==null)return;q.entrySet().removeIf(e->e.getValue().snapshot().nodes().contains(player.getUUID()));}
    public static void forget(MinecraftServer server){QUEUED.remove(server);}
    private static void tell(Entity entity,String message){if(entity instanceof ServerPlayer p)CarryInteractions.message(p,message);}
}
