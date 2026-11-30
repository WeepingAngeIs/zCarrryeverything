package dev.anya.carryeverything.house;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.PistonEvent;

/** Forward-only evidence of player placement. Missing evidence never means ownership. */
public final class PlacementLedger extends SavedData {
    private static final String STAMP="carryeverything.placement_stamp";
    private record Entry(UUID owner,String block,UUID stamp){}
    private final Map<String,Entry> placements=new HashMap<>();
    private static final Map<net.minecraft.server.MinecraftServer,PlacementLedger> LOADED=new java.util.WeakHashMap<>();
    private static final Map<net.minecraft.server.MinecraftServer,java.util.List<Runnable>> PENDING=new java.util.WeakHashMap<>();
    private static void defer(ServerLevel level,Runnable action){PENDING.computeIfAbsent(level.getServer(),s->new java.util.ArrayList<>()).add(action);}
    public static void tick(net.minecraft.server.MinecraftServer server){var actions=PENDING.remove(server);if(actions!=null)for(var action:actions)action.run();}
    private static String key(ServerLevel level,BlockPos pos){return level.dimension().location()+"/"+pos.asLong();}
    public static PlacementLedger get(ServerLevel level){return LOADED.computeIfAbsent(level.getServer(),s->s.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(PlacementLedger::new,PlacementLedger::load,null),"carryeverything_placements"));}
    public static void record(ServerLevel level,BlockPos pos,UUID owner){
        var ledger=get(level);var be=level.getBlockEntity(pos);UUID stamp=be==null?null:UUID.randomUUID();
        if(be!=null){be.getPersistentData().putUUID(STAMP,stamp);be.setChanged();}
        ledger.placements.put(key(level,pos),new Entry(owner,BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString(),stamp)); ledger.setDirty();
    }
    public static void forget(ServerLevel level,BlockPos pos){var ledger=get(level);if(ledger.placements.remove(key(level,pos))!=null)ledger.setDirty();}
    public static UUID owner(ServerLevel level,BlockPos pos){
        Entry e=get(level).placements.get(key(level,pos));
        if(e==null||!e.block.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString()))return null;
        var be=level.getBlockEntity(pos);
        if(e.stamp!=null&&(be==null||!be.getPersistentData().hasUUID(STAMP)||!be.getPersistentData().getUUID(STAMP).equals(e.stamp)))return null;
        if(e.stamp==null&&be!=null)return null;
        return e.owner;
    }
    /** Called at successful world mutation, including explosions/commands. Property-only changes preserve identity. */
    public static void changed(ServerLevel level,BlockPos pos,net.minecraft.world.level.block.state.BlockState before,net.minecraft.world.level.block.state.BlockState after){
        if(before.getBlock()==after.getBlock())return;
        var ledger=LOADED.get(level.getServer());
        if(ledger!=null&&ledger.placements.remove(key(level,pos))!=null)ledger.setDirty();
    }
    public static void unload(net.minecraft.server.MinecraftServer server){LOADED.remove(server);PENDING.remove(server);}
    public static boolean wasPlayerPlaced(ServerLevel level,BlockPos pos){return owner(level,pos)!=null;}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void placed(BlockEvent.EntityPlaceEvent event){
        if(dev.anya.carryeverything.block.BlockProtection.isProbing())return;
        if(event.getEntity() instanceof ServerPlayer p && event.getLevel() instanceof ServerLevel level){
            BlockPos pos=event.getPos().immutable(); var expected=event.getPlacedBlock();
            defer(level,()->{if(!event.isCanceled()&&level.hasChunkAt(pos)&&level.getBlockState(pos).equals(expected))record(level,pos,p.getUUID());});
        }
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void broken(BlockEvent.BreakEvent event){
        if(dev.anya.carryeverything.block.BlockProtection.isProbing())return;
        if(event.getLevel() instanceof ServerLevel level){BlockPos pos=event.getPos().immutable(); var old=event.getState();defer(level,()->{if(!event.isCanceled()&&!level.getBlockState(pos).equals(old))forget(level,pos);});}
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void piston(PistonEvent.Pre event){
        // A piston changes provenance positions; unsupported movement invalidates rather than inventing ownership.
        if(event.getLevel() instanceof ServerLevel level)for(int i=0;i<=13;i++)forget(level,event.getPos().relative(event.getDirection(),i));
    }
    private static PlacementLedger load(CompoundTag tag,HolderLookup.Provider registries){
        var data=new PlacementLedger(); ListTag list=tag.getList("entries",Tag.TAG_COMPOUND);
        for(int i=0;i<list.size();i++){CompoundTag e=list.getCompound(i);if(e.hasUUID("owner"))data.placements.put(e.getString("key"),new Entry(e.getUUID("owner"),e.getString("block"),e.hasUUID("stamp")?e.getUUID("stamp"):null));}return data;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries){
        ListTag list=new ListTag(); placements.forEach((key,e)->{CompoundTag row=new CompoundTag();row.putString("key",key);row.putUUID("owner",e.owner);row.putString("block",e.block);if(e.stamp!=null)row.putUUID("stamp",e.stamp);list.add(row);});tag.put("entries",list);return tag;
    }
}
