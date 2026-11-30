package dev.anya.carryeverything;

import dev.anya.carryeverything.block.BlockCarryService;
import dev.anya.carryeverything.block.AssemblyCustodyService;
import dev.anya.carryeverything.carry.CarryManager;
import dev.anya.carryeverything.carry.CarrySeatEntity;
import dev.anya.carryeverything.house.HouseBodyEntity;
import dev.anya.carryeverything.house.HouseController;
import dev.anya.carryeverything.house.HouseSelection;
import dev.anya.carryeverything.portal.CarryPortals;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class CarryEvents {
    private CarryEvents() {}
    public static void applyRules(MinecraftServer server) {
        var m=CarryManager.get(server);
        m.configure(new CarryManager.Rules(CarryConfig.CAPACITY.get(),CarryConfig.DEPTH.get(),CarryConfig.SHOULDERS.get(),CarryConfig.MOBS.get(),CarryConfig.MODDED_ENTITIES.get(),CarryConfig.MAX_WIDTH.get(),CarryConfig.MAX_HEIGHT.get(),CarryConfig.strings(CarryConfig.ENTITY_ALLOW),CarryConfig.strings(CarryConfig.ENTITY_DENY),CarryConfig.POP_VOLUME.get().floatValue()));
        m.setExternalHandBlocked(e -> e instanceof ServerPlayer p && (BlockCarryService.hasBlock(p)||AssemblyCustodyService.hasCustody(p)));
        m.setExternalAttachGuard((carrier,rider)-> {
            String coexistence=dev.anya.carryeverything.compat.CarryOnCompat.denial(carrier,rider);
            if(coexistence!=null)return dev.anya.carryeverything.carry.CarryResult.deny(coexistence);
            for(var endpoint:java.util.List.of(carrier,rider))for(var id:m.snapshot(endpoint).nodes()) {
                var member=id.equals(endpoint.getUUID())?endpoint:m.entity(id);
                if(member instanceof ServerPlayer p && (AssemblyCustodyService.hasCustody(p)||HouseController.isInsideHouse(p)))
                    return dev.anya.carryeverything.carry.CarryResult.deny("Place or recover house custody before joining a carry tree.");
            }
            boolean spawner=false;
            for(var id:m.snapshot(rider).nodes()) {
                var member=id.equals(rider.getUUID())?rider:m.entity(id);
                if(member instanceof ServerPlayer p && BlockCarryService.hasSpawner(p)) {
                    if(!p.isCreative())return dev.anya.carryeverything.carry.CarryResult.deny("Only Creative players may move a spawner, including through seats.");
                    spawner=true;
                }
            }
            if(spawner) {
                net.minecraft.world.entity.LivingEntity ancestor=carrier;
                while(ancestor!=null) {
                    if(!(ancestor instanceof ServerPlayer p)||!p.isCreative())return dev.anya.carryeverything.carry.CarryResult.deny("Every carrier moving a spawner must be an authorized Creative player.");
                    var parent=m.carrierOf(ancestor); ancestor=parent==null?null:m.entity(parent);
                }
            }
            return dev.anya.carryeverything.carry.CarryResult.ok();
        });
        BlockCarryService.configure(new BlockCarryService.Rules(CarryConfig.BLOCKS.get(),CarryConfig.MODDED_BLOCKS.get(),CarryConfig.TOUGH_HARDNESS.get(),CarryConfig.MIN_PICKUP_TICKS.get(),CarryConfig.MAX_PICKUP_TICKS.get(),CarryConfig.strings(CarryConfig.BLOCK_ALLOW),CarryConfig.strings(CarryConfig.BLOCK_DENY),CarryConfig.strings(CarryConfig.CLAIM_MODS)));
        AssemblyCustodyService.configure(new AssemblyCustodyService.Rules(CarryConfig.HOUSES.get(),CarryConfig.HOUSE_CAP.get(),CarryConfig.HOUSE_AXIS.get(),CarryConfig.HOUSE_PICKUP_TICKS.get(),CarryConfig.HOUSE_PREVIEW_TICKS.get()),HouseController.get(server));
    }
    @SubscribeEvent public static void start(ServerStartedEvent event) { dev.anya.carryeverything.house.PlacementLedger.get(event.getServer().overworld()); applyRules(event.getServer()); }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        MinecraftServer server=event.getServer();
        dev.anya.carryeverything.house.PlacementLedger.tick(server);
        for(var p:server.getPlayerList().getPlayers())if(BlockCarryService.hasSpawner(p)) {
            if(CarryPolicies.spawnerTransportDenial(p)!=null)CarryManager.get(server).detachAffected(p,true);
        }
        CarryPortals.tick(server);
        CarryManager.get(server).tick();
        BlockCarryService.tick(server);
        AssemblyCustodyService.tick(server);
        HouseController.tick(server);
        HouseSelection.tick(server);
        MobCarryBehavior.tick(server);
        CarryBlockVisuals.tick(server);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void dismount(EntityMountEvent event) {
        if(event.isDismounting() && event.getEntityBeingMounted() instanceof CarrySeatEntity && event.getLevel() instanceof ServerLevel level)
            CarryManager.get(level.getServer()).onDismount(event.getEntityMounting());
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if(event.getEntity() instanceof ServerPlayer p) {
            CarryPortals.recover(p);
            CarryManager.get(p.server).recover(p);
            BlockCarryService.recover(p);
            HouseController.onLogin(p);
        }
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if(event.getEntity() instanceof ServerPlayer p) {
            HouseController.onLogout(p);
            CarryPortals.cancelFor(p);
            CarryManager.get(p.server).detachAffected(p,true);
            BlockCarryService.cancelPickup(p);
            CarryInteractions.forget(p);
            CarryBlockVisuals.remove(p);
        }
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void death(LivingDeathEvent event) {
        if(event.getEntity().level() instanceof ServerLevel l) {
            CarryManager.get(l.getServer()).detachAffected(event.getEntity(),true);
            if(event.getEntity() instanceof ServerPlayer p) { HouseController.onDeath(p); CarryPortals.cancelFor(p); BlockCarryService.cancelPickup(p); CarryBlockVisuals.remove(p); }
        }
    }
    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        // Consent preferences persist across death, but a previous vehicle is never restored.
        var old=event.getOriginal().getPersistentData(); var next=event.getEntity().getPersistentData();
        next.putBoolean(CarryManager.ALLOW_KEY,old.getBoolean(CarryManager.ALLOW_KEY));
        next.putBoolean(CarryManager.SHOULDERS_KEY,old.getBoolean(CarryManager.SHOULDERS_KEY));
        next.putInt(CarryInteractions.SLOT_KEY,old.getInt(CarryInteractions.SLOT_KEY));
    }
    @SubscribeEvent(receiveCanceled=true) public static void join(EntityJoinLevelEvent event) {
        if(event.getLevel() instanceof ServerLevel l && event.loadedFromDisk()) {
            if(event.getEntity() instanceof HouseBodyEntity body){HouseController.queueLoaded(body,event::isCanceled);return;}
            if(event.isCanceled())return;
            if(event.getEntity().getTags().contains("carryeverything_ephemeral_display")){event.setCanceled(true);return;}
            l.getServer().execute(() -> { if(!event.getEntity().isRemoved()) { CarryPortals.recover(event.getEntity()); CarryManager.get(l.getServer()).recover(event.getEntity()); } });
        }
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        HouseController.stopping(event.getServer());
        var m=CarryManager.get(event.getServer());
        for(var p:event.getServer().getPlayerList().getPlayers()) m.detachAffected(p,false);
        CarryBlockVisuals.clear(event.getServer());
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { CarryManager.forget(event.getServer()); CarryPortals.forget(event.getServer()); HouseController.forget(event.getServer()); dev.anya.carryeverything.house.PlacementLedger.unload(event.getServer()); }
}
