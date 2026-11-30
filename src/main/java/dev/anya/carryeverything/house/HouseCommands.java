package dev.anya.carryeverything.house;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.anya.carryeverything.CarryInteractions;
import dev.anya.carryeverything.block.AssemblyCustodyService;
import dev.anya.carryeverything.block.BlockCarryService;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** Normal player commands; all authority remains in the source and custody services. */
public final class HouseCommands {
    private HouseCommands() { }
    public static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal("house")
                .executes(c -> { c.getSource().sendSuccess(() -> Component.literal("House prototype: look at your placed block in an authorized claim; /carry house scan; preview and correct; confirm the candidate. /carry house status shows durable custody and recovery."),false);return 1; })
                .then(Commands.literal("scan").executes(c -> respond(c.getSource().getPlayerOrException(),HouseSelection.scan(c.getSource().getPlayerOrException()))))
                .then(Commands.literal("preview").executes(c -> { ServerPlayer p=c.getSource().getPlayerOrException();HouseSelection.show(p);return HouseSelection.candidate(p).isPresent()?1:0; }))
                .then(Commands.literal("bounds").then(Commands.argument("from",BlockPosArgument.blockPos())
                        .then(Commands.argument("to",BlockPosArgument.blockPos()).executes(c -> respond(c.getSource().getPlayerOrException(),
                                HouseSelection.bounds(c.getSource().getPlayerOrException(),BlockPosArgument.getBlockPos(c,"from"),BlockPosArgument.getBlockPos(c,"to")))))))
                .then(Commands.literal("include").then(Commands.argument("position",BlockPosArgument.blockPos()).executes(c -> respond(c.getSource().getPlayerOrException(),
                        HouseSelection.edit(c.getSource().getPlayerOrException(),BlockPosArgument.getBlockPos(c,"position"),true)))))
                .then(Commands.literal("exclude").then(Commands.argument("position",BlockPosArgument.blockPos()).executes(c -> respond(c.getSource().getPlayerOrException(),
                        HouseSelection.edit(c.getSource().getPlayerOrException(),BlockPosArgument.getBlockPos(c,"position"),false)))))
                .then(Commands.literal("confirm").then(Commands.argument("candidate",UuidArgument.uuid()).executes(c -> {
                    ServerPlayer p=c.getSource().getPlayerOrException();
                    var candidate=HouseSelection.candidate(p);
                    if(!CarryInteractions.glove(p))return respond(p,BlockCarryService.Result.no("Hold the Carry Glove and an appropriate tool before confirming a lift."));
                    if(candidate.isEmpty()||!candidate.get().candidateId().equals(UuidArgument.getUuid(c,"candidate")))
                        return respond(p,BlockCarryService.Result.no("That preview is missing or expired. Scan again."));
                    return respond(p,AssemblyCustodyService.beginCapture(p,candidate.get().candidateId(),HouseController.overhead(p,candidate.get().size())));
                })))
                .then(Commands.literal("place").then(Commands.argument("token",UuidArgument.uuid())
                        .then(Commands.argument("origin",BlockPosArgument.blockPos()).executes(c -> respond(c.getSource().getPlayerOrException(),
                                AssemblyCustodyService.place(c.getSource().getPlayerOrException(),UuidArgument.getUuid(c,"token"),BlockPosArgument.getBlockPos(c,"origin")))))))
                .then(Commands.literal("park").executes(c -> respond(c.getSource().getPlayerOrException(),HouseController.park(c.getSource().getPlayerOrException()))))
                .then(Commands.literal("resume").then(Commands.argument("token",UuidArgument.uuid()).executes(c -> respond(c.getSource().getPlayerOrException(),
                        AssemblyCustodyService.recover(c.getSource().getPlayerOrException(),UuidArgument.getUuid(c,"token"))))))
                .then(Commands.literal("recover").then(Commands.argument("token",UuidArgument.uuid()).executes(c -> respond(c.getSource().getPlayerOrException(),
                        AssemblyCustodyService.recover(c.getSource().getPlayerOrException(),UuidArgument.getUuid(c,"token"))))))
                .then(Commands.literal("cancel").executes(c -> { ServerPlayer p=c.getSource().getPlayerOrException();HouseController.cancel(p);return respond(p,BlockCarryService.Result.ok("Canceled the uncommitted preview or lift. Existing durable custody remains recoverable.")); }))
                .then(Commands.literal("status").executes(c -> { ServerPlayer p=c.getSource().getPlayerOrException();c.getSource().sendSuccess(()->Component.literal(HouseController.status(p)),false);return 1; }))
                .then(Commands.literal("profile").requires(s->s.hasPermission(2)).executes(c -> {
                    var m=HouseTransport.metrics();
                    c.getSource().sendSuccess(()->Component.literal(String.format(java.util.Locale.ROOT,
                            "House movement planner: %d bodies, %d plans, mean %.2f us, max %.2f us, %d translated moves. This excludes claim hooks, custody IO and whole-server tick cost.",
                            m.activeBodies(),m.planningCalls(),m.meanPlanMicros(),m.maxPlanMicros(),m.committedMoves())),false);return 1;
                }));
    }
    private static int respond(ServerPlayer player,BlockCarryService.Result result){CarryInteractions.message(player,result.message());return result.success()?1:0;}
}
