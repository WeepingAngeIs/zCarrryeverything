package dev.anya.carryeverything;

import dev.anya.carryeverything.block.BlockCarryService;
import dev.anya.carryeverything.block.BlockProtection;
import dev.anya.carryeverything.block.ClaimProtection;
import dev.anya.carryeverything.carry.CarryManager;
import dev.anya.carryeverything.carry.CarryResult;
import dev.anya.carryeverything.carry.SeatSlot;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** The ordinary right-click event is the gameplay entry point, after protection listeners. */
public final class CarryInteractions {
    public static final String SLOT_KEY = "carryeverything.selected_slot";
    private static final Map<UUID, Long> LAST_ACTION = new HashMap<>();
    private static final ThreadLocal<Boolean> ENTITY_PROBE=ThreadLocal.withInitial(()->false);
    private CarryInteractions() {}
    public static boolean glove(Player player) {
        return player.getMainHandItem().is(CarryItems.GLOVE.get()) || player.getOffhandItem().is(CarryItems.GLOVE.get());
    }
    public static SeatSlot selected(Player player) { return SeatSlot.fromOrdinal(player.getPersistentData().getInt(SLOT_KEY)); }
    private static boolean ready(ServerPlayer player) {
        long time = player.serverLevel().getGameTime();
        Long last = LAST_ACTION.put(player.getUUID(), time);
        return last == null || time - last >= 3;
    }
    public static void forget(ServerPlayer player) { LAST_ACTION.remove(player.getUUID()); }
    public static void message(ServerPlayer player, String text) {
        if(Boolean.getBoolean("carryeverything.ci"))CarryEverything.LOGGER.info("CARRY_RESPONSE {}: {}",player.getScoreboardName(),text);
        player.displayClientMessage(Component.literal(text), true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void handleEntityInteraction(PlayerInteractEvent.EntityInteract event) {
        if(ENTITY_PROBE.get())return;
        if (!glove(event.getEntity()) || event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getTarget() instanceof LivingEntity target)) return;
        if (event.getEntity() instanceof ServerPlayer player) {
            if (ready(player)) {
                String denied = ClaimProtection.entityDenial(player, target, CarryConfig.strings(CarryConfig.CLAIM_MODS));
                if (denied == null && !player.hasLineOfSight(target)) denied = "That entity is not in view.";
                if(denied==null) {
                    // Finish the entire protection event, including listeners registered later at LOWEST,
                    // before changing any seat. This probe never invokes vanilla's entity interaction.
                    ENTITY_PROBE.set(true);
                    try {
                        var probe=new PlayerInteractEvent.EntityInteract(player,event.getHand(),target);
                        if(net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(probe).isCanceled())denied="Entity interaction protection denied the pickup.";
                    } catch(RuntimeException ex){denied="The interaction protection could not be verified.";}
                    finally{ENTITY_PROBE.set(false);}
                }
                if (denied != null) message(player, denied);
                else {
                    CarryResult result = CarryManager.get(player.server).tryAttach(player, player, target, selected(player));
                    message(player, result.success() ? "Carrying in " + selected(player).name().toLowerCase() + ". /carry drop to put down." : result.message());
                }
            }
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void handleBlockInteraction(PlayerInteractEvent.RightClickBlock event) {
        if (BlockProtection.isProbing() || !glove(event.getEntity()) || event.getHand() != InteractionHand.MAIN_HAND
                || event.getUseBlock() == TriState.FALSE || event.getUseItem() == TriState.FALSE) return;
        if (event.getEntity() instanceof ServerPlayer player && ready(player)) {
            if (BlockCarryService.hasBlock(player)) {
                var result = BlockCarryService.place(player, event.getPos().relative(event.getFace()), event.getFace());
                message(player, result.message());
            } else if (CarryManager.get(player.server).childInSlot(player, SeatSlot.HAND) != null) {
                message(player, "Put down the entity in your hand first.");
            } else {
                var result = BlockCarryService.beginPickup(player, event.getPos(), event.getFace());
                message(player, result.message());
            }
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void handleAirInteraction(PlayerInteractEvent.RightClickItem event) {
        if (!glove(event.getEntity()) || event.getHand() != InteractionHand.MAIN_HAND) return;
        // A tool in the main hand and glove in the offhand must still be usable normally in air.
        if (!event.getEntity().getMainHandItem().is(CarryItems.GLOVE.get())) return;
        if (event.getEntity() instanceof ServerPlayer player && ready(player)) CarryCommands.drop(player, false);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }
}
