package dev.anya.carryeverything;

import com.mojang.brigadier.arguments.StringArgumentType;
import dev.anya.carryeverything.block.BlockCarryService;
import dev.anya.carryeverything.block.ClaimProtection;
import dev.anya.carryeverything.carry.CarryManager;
import dev.anya.carryeverything.carry.SeatSlot;
import java.util.UUID;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class CarryCommands {
    private CarryCommands() {}
    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        var root = Commands.literal("carry")
                .executes(c -> { c.getSource().sendSuccess(() -> Component.literal("Carry Glove: right-click to pick up. /carry allow on; /carry shoulders on; /carry seat head|left|right|hand; /carry drop; /carry leave; /carry status"), false); return 1; })
                .then(Commands.literal("allow").then(Commands.argument("value", StringArgumentType.word())
                        .suggests((c,b) -> SharedSuggestionProvider.suggest(new String[]{"on","off"}, b))
                        .executes(c -> toggle(c.getSource().getPlayerOrException(), CarryManager.ALLOW_KEY, StringArgumentType.getString(c,"value")))))
                .then(Commands.literal("shoulders").then(Commands.argument("value", StringArgumentType.word())
                        .suggests((c,b) -> SharedSuggestionProvider.suggest(new String[]{"on","off"}, b))
                        .executes(c -> toggle(c.getSource().getPlayerOrException(), CarryManager.SHOULDERS_KEY, StringArgumentType.getString(c,"value")))))
                .then(Commands.literal("seat").then(Commands.argument("slot", StringArgumentType.word())
                        .suggests((c,b) -> SharedSuggestionProvider.suggest(new String[]{"head","left","right","hand"}, b))
                        .executes(c -> { ServerPlayer p = c.getSource().getPlayerOrException(); try {
                            SeatSlot slot = SeatSlot.parse(StringArgumentType.getString(c,"slot"));
                            p.getPersistentData().putInt(CarryInteractions.SLOT_KEY, slot.ordinal());
                            CarryInteractions.message(p,"Selected " + slot.name().toLowerCase() + " seat."); return 1;
                        } catch (IllegalArgumentException e) { CarryInteractions.message(p,e.getMessage()); return 0; } })))
                .then(Commands.literal("drop").executes(c -> drop(c.getSource().getPlayerOrException(),false))
                        .then(Commands.literal("all").executes(c -> drop(c.getSource().getPlayerOrException(),true))))
                .then(Commands.literal("leave").executes(c -> { ServerPlayer p = c.getSource().getPlayerOrException(); CarryManager.get(p.server).detachAffected(p,true); return 1; }))
                .then(Commands.literal("cancel").executes(c -> { ServerPlayer p=c.getSource().getPlayerOrException();BlockCarryService.cancelPickup(p);dev.anya.carryeverything.house.HouseController.cancel(p); return 1; }))
                .then(Commands.literal("recover").executes(c -> { ServerPlayer p = c.getSource().getPlayerOrException(); var result=BlockCarryService.recover(p); CarryManager.get(p.server).recover(p); CarryInteractions.message(p, result.message()); return result.success()?1:0; }))
                .then(Commands.literal("status").executes(c -> { ServerPlayer p = c.getSource().getPlayerOrException(); var m = CarryManager.get(p.server); c.getSource().sendSuccess(() -> Component.literal("Carry: participation " + p.getPersistentData().getBoolean(CarryManager.ALLOW_KEY) + ", slot " + CarryInteractions.selected(p) + ", children " + m.childrenOf(p).size() + ". " + BlockCarryService.describe(p)), false); return 1; }))
                .then(Commands.literal("give").requires(s -> s.hasPermission(2)).executes(c -> { c.getSource().getPlayerOrException().getInventory().add(new ItemStack(CarryItems.GLOVE.get())); return 1; }))
                .then(Commands.literal("settings").requires(s -> s.hasPermission(2)).executes(c -> { c.getSource().sendSuccess(() -> Component.literal("Server settings: Seating | Carryable entities | Protected blocks | Tough blocks | Mob behavior | House prototype. Edit world/serverconfig/carryeverything-server.toml. Capacity " + CarryConfig.CAPACITY.get() + "; mob behavior " + CarryConfig.MOBS.get() + "; house prototype " + CarryConfig.HOUSES.get() + "."), false); return 1; }))
                .then(Commands.literal("profile").requires(s -> s.hasPermission(2)).executes(c -> { var m = CarryManager.get(c.getSource().getServer()).metrics(); c.getSource().sendSuccess(() -> Component.literal("Carry edges=" + m.activeEdges() + ", samples=" + m.measuredTicks() + ", mean=" + String.format(java.util.Locale.ROOT,"%.2f",m.meanTickMicros()) + " us, max=" + String.format(java.util.Locale.ROOT,"%.2f",m.maxTickMicros()) + " us. Measures carry service, not whole-server MSPT."),false); return 1; }))
                .then(Commands.literal("seatmob").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("carrier", EntityArgument.entity()).then(Commands.argument("rider",EntityArgument.entity())
                                .then(Commands.argument("slot",StringArgumentType.word()).executes(c -> {
                                    ServerPlayer p = c.getSource().getPlayerOrException();
                                    Entity carrier=EntityArgument.getEntity(c,"carrier"), rider=EntityArgument.getEntity(c,"rider");
                                    if (!(carrier instanceof LivingEntity a) || !(rider instanceof LivingEntity b)) return 0;
                                    String denial=ClaimProtection.entityDenial(p,a,CarryConfig.strings(CarryConfig.CLAIM_MODS)); if (denial==null) denial=ClaimProtection.entityDenial(p,b,CarryConfig.strings(CarryConfig.CLAIM_MODS));
                                    if (denial!=null) { CarryInteractions.message(p,denial); return 0; }
                                    try { var result=CarryManager.get(p.server).tryAttachMob(a,b,SeatSlot.parse(StringArgumentType.getString(c,"slot"))); CarryInteractions.message(p,result.message()); return result.success()?1:0; }
                                    catch (IllegalArgumentException e) { CarryInteractions.message(p,e.getMessage()); return 0; }
                                })))));
        root.then(dev.anya.carryeverything.house.HouseCommands.node());
        event.getDispatcher().register(root);
    }
    private static int toggle(ServerPlayer player, String key, String value) {
        if (!value.equals("on") && !value.equals("off")) { CarryInteractions.message(player,"Use on or off."); return 0; }
        boolean enable=value.equals("on");
        player.getPersistentData().putBoolean(key,enable);
        if (!enable && key.equals(CarryManager.ALLOW_KEY)) CarryManager.get(player.server).detachAffected(player,true);
        if(key.equals(CarryManager.ALLOW_KEY))dev.anya.carryeverything.house.HouseController.participationChanged(player);
        if (!enable && key.equals(CarryManager.SHOULDERS_KEY)) {
            var m=CarryManager.get(player.server);
            for (SeatSlot slot : new SeatSlot[]{SeatSlot.LEFT_SHOULDER,SeatSlot.RIGHT_SHOULDER}) {
                UUID id=m.childInSlot(player,slot); LivingEntity child=id==null?null:m.entity(id); if(child!=null)m.detach(child,false);
            }
        }
        CarryInteractions.message(player,(key.equals(CarryManager.ALLOW_KEY)?"Being carried":"Shoulder seats")+" "+value+"."); return 1;
    }
    public static int drop(ServerPlayer player, boolean all) {
        var manager=CarryManager.get(player.server);
        if(all)manager.dropChildren(player,true);
        else { UUID id=manager.childInSlot(player,CarryInteractions.selected(player)); LivingEntity child=id==null?null:manager.entity(id); if(child!=null)manager.detach(child,true); }
        if(BlockCarryService.hasBlock(player)) CarryInteractions.message(player,"Your block is safe in carry custody. Right-click a valid surface to place it.");
        return 1;
    }
}
