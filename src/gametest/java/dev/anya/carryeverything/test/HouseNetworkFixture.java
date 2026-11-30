package dev.anya.carryeverything.test;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.anya.carryeverything.CarryConfig;
import dev.anya.carryeverything.block.AssemblyCustodyService;
import dev.anya.carryeverything.block.BlockProtection;
import dev.anya.carryeverything.block.CarryBlockPermissionEvent;
import dev.anya.carryeverything.block.OpacAdapter;
import dev.anya.carryeverything.house.HouseSelection;
import dev.anya.carryeverything.house.HouseBodyEntity;
import dev.anya.carryeverything.house.HouseController;
import dev.anya.carryeverything.house.HouseCollisions;
import dev.anya.carryeverything.house.HouseTransport;
import dev.anya.carryeverything.house.PlacementLedger;
import dev.anya.carryeverything.house.network.HouseNetwork;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/** Test-only preparation and observations. No fixture calls a house action API. */
public final class HouseNetworkFixture {
    private static final Gson JSON = new Gson();
    private static final UUID SESSION = UUID.randomUUID();
    public static final BlockPos SOURCE = new BlockPos(2, 65, 2);
    public static final BlockPos DESTINATION = new BlockPos(16, 65, 2);
    public static final BlockPos FINAL_DESTINATION = new BlockPos(16, 65, 10);
    public static final BlockPos FLOATING = new BlockPos(8, 67, 2);
    public static final BlockPos OTHER_PLACER = new BlockPos(5, 68, 5);
    public static final BlockPos LATE_VETO = FINAL_DESTINATION.offset(3, 3, 3);
    private static boolean denySpawner;
    private static boolean denyLatePlacement;
    private static int spawnerDenials;
    private static int latePlacementDenials;
    private static int realPlacementEvents;
    private static UUID lastToken;

    private HouseNetworkFixture() { }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("carryhousetest")
                .requires(source -> Boolean.getBoolean("carryeverything.ci") && source.hasPermission(4))
                .then(Commands.literal("setup").executes(ctx -> execute(ctx.getSource(), "setup")))
                .then(Commands.literal("kit").then(Commands.argument("kind", StringArgumentType.word())
                        .executes(ctx -> execute(ctx.getSource(), "kit:" + StringArgumentType.getString(ctx, "kind")))))
                .then(Commands.literal("seed-chest").executes(ctx -> execute(ctx.getSource(), "seed-chest")))
                .then(Commands.literal("seed-spawner").executes(ctx -> execute(ctx.getSource(), "seed-spawner")))
                .then(Commands.literal("remove-scaffold").executes(ctx -> execute(ctx.getSource(), "remove-scaffold")))
                .then(Commands.literal("travel-guard").executes(ctx -> execute(ctx.getSource(), "travel-guard")))
                .then(Commands.literal("deny-spawner").then(Commands.argument("enabled", BoolArgumentType.bool())
                        .executes(ctx -> { denySpawner = BoolArgumentType.getBool(ctx, "enabled"); return emit(ctx.getSource(), snapshot(ctx.getSource().getServer())); })))
                .then(Commands.literal("late-place-veto").then(Commands.argument("enabled", BoolArgumentType.bool())
                        .executes(ctx -> { denyLatePlacement = BoolArgumentType.getBool(ctx, "enabled"); return emit(ctx.getSource(), snapshot(ctx.getSource().getServer())); })))
                .then(Commands.literal("snapshot").executes(ctx -> emit(ctx.getSource(), snapshot(ctx.getSource().getServer())))));
    }

    private static int execute(CommandSourceStack source, String operation) {
        try {
            MinecraftServer server = source.getServer();
            if (operation.equals("setup")) setup(server);
            else if (operation.startsWith("kit:")) kit(server, operation.substring(4));
            else if (operation.equals("seed-chest")) seedChest(server);
            else if (operation.equals("seed-spawner")) seedSpawner(server);
            else if (operation.equals("travel-guard")) return emit(source, travelGuard(server));
            else if (operation.equals("remove-scaffold")) {
                // These supports are explicitly fixture preparation, never
                // selected house cells and never recorded as player-owned.
                server.overworld().setBlock(FLOATING.below(), Blocks.AIR.defaultBlockState(), 3);
                server.overworld().setBlock(FLOATING.below(2), Blocks.AIR.defaultBlockState(), 3);
            }
            return emit(source, snapshot(server));
        } catch (RuntimeException error) {
            JsonObject result = new JsonObject();
            result.addProperty("error", error.toString());
            return emit(source, result);
        }
    }

    private static int emit(CommandSourceStack source, JsonObject result) {
        source.sendSuccess(() -> Component.literal("CARRYHOUSETEST_JSON " + JSON.toJson(result)), false);
        return result.has("error") ? 0 : 1;
    }

    private static ServerPlayer actor(MinecraftServer server, String name) {
        ServerPlayer player = server.getPlayerList().getPlayerByName(name);
        if (player == null || player instanceof FakePlayer) throw new IllegalStateException("Real connected actor required: " + name);
        return player;
    }

    private static JsonObject travelGuard(MinecraftServer server) {
        ServerPlayer player = actor(server, "CarryA");
        if (!AssemblyCustodyService.hasCustody(player)) throw new IllegalStateException("Travel guard requires existing real house custody");
        ServerLevel source = player.serverLevel(), destination = server.getLevel(Level.NETHER);
        if (destination == null) throw new IllegalStateException("Actual Nether level is unavailable");
        Vec3 before = player.position();
        // Exercise the actual public boolean overload, including its mixin.
        // Same-level correction is a paired control at the current position;
        // no house movement, custody or claim method is called by this fixture.
        boolean sameDimension = player.teleportTo(source, before.x, before.y, before.z,
                java.util.Set.of(), player.getYRot(), player.getXRot());
        boolean sameStayed = player.serverLevel() == source && player.position().distanceToSqr(before) < 1.0E-12;
        boolean crossDimension = player.teleportTo(destination, before.x, before.y, before.z,
                java.util.Set.of(), player.getYRot(), player.getXRot());
        JsonObject observed = new JsonObject();
        observed.addProperty("api", "ServerPlayer.teleportTo(ServerLevel,double,double,double,Set,float,float):boolean");
        observed.addProperty("sameDimensionReturned", sameDimension);
        observed.addProperty("sameDimensionStayed", sameStayed);
        observed.addProperty("crossDimensionReturned", crossDimension);
        observed.addProperty("sourceDimension", source.dimension().location().toString());
        observed.addProperty("finalDimension", player.serverLevel().dimension().location().toString());
        observed.add("beforePosition", vector(before));
        observed.add("afterPosition", vector(player.position()));
        JsonObject result = snapshot(server);
        result.add("travelGuard", observed);
        return result;
    }

    private static void setup(MinecraftServer server) {
        for (String name : List.of("CarryA", "CarryB")) {
            ServerPlayer player = actor(server, name);
            if (AssemblyCustodyService.hasCustody(player)) throw new IllegalStateException("Setup refuses to erase active house custody");
        }
        if (!CarryConfig.HOUSES.get()) throw new IllegalStateException("Enable the real housePrototype server config before launching this profile");
        ServerLevel level = server.overworld();
        for (int x = -8; x <= 40; x++) for (int z = -8; z <= 24; z++) {
            level.setBlock(new BlockPos(x, 64, z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
            for (int y = 65; y <= 80; y++) level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 2);
        }
        level.setBlock(FLOATING.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(FLOATING.below(2), Blocks.STONE.defaultBlockState(), 3);
        for (int y = 65; y <= 76; y++) for (int z = 0; z <= 15; z++)
            level.setBlock(new BlockPos(22, y, z), Blocks.STONE.defaultBlockState(), 2);
        level.setDayTime(6000);
        server.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        server.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        for (String name : List.of("CarryA", "CarryB")) {
            ServerPlayer player = actor(server, name);
            player.setGameMode(GameType.CREATIVE);
            player.getAttribute(Attributes.SCALE).setBaseValue(1);
            player.setHealth(player.getMaxHealth());
            player.getFoodData().setFoodLevel(20);
            player.getFoodData().setSaturation(5);
            player.setShiftKeyDown(false);
            player.teleportTo(level, name.equals("CarryA") ? 0.5 : 18.5, 65, 3.5, java.util.Set.of(), 0, 0);
            player.setDeltaMovement(Vec3.ZERO);
        }
        denySpawner = denyLatePlacement = false;
        spawnerDenials = latePlacementDenials = realPlacementEvents = 0;
        lastToken = null;
        kit(server, "build");
    }

    private static void kit(MinecraftServer server, String kind) {
        for (String name : List.of("CarryA", "CarryB")) {
            ServerPlayer player = actor(server, name);
            if (kind.equals("build")) {
                player.getInventory().clearContent();
                player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 64));
                player.getInventory().setItem(1, new ItemStack(Items.CHEST));
                player.getInventory().setItem(2, new ItemStack(Items.SPAWNER));
                player.getInventory().setItem(3, new ItemStack(Items.NETHERITE_AXE));
                player.getInventory().setItem(4, new ItemStack(Items.DIAMOND_PICKAXE));
                player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                player.getAbilities().flying = true; // Construction setup only.
            } else if (kind.equals("tools")) {
                player.getInventory().setItem(0, new ItemStack(Items.NETHERITE_AXE));
                player.getInventory().setItem(1, new ItemStack(Items.DIAMOND_PICKAXE));
                player.getInventory().setItem(2, new ItemStack(Items.OAK_PLANKS, 64));
                player.getInventory().setItem(3, new ItemStack(Items.CHEST));
                player.getInventory().setItem(4, new ItemStack(Items.SPAWNER));
                player.setItemInHand(InteractionHand.OFF_HAND, NetworkFixture.glove());
                player.getAbilities().flying = false;
                player.setGameMode(GameType.SURVIVAL);
            } else if (kind.equals("spawner")) {
                if (!name.equals("CarryA")) continue;
                player.getInventory().setItem(4, new ItemStack(Items.SPAWNER));
                player.getInventory().selected = 4;
                player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                player.getAbilities().flying = false;
            } else if (kind.equals("repair")) {
                if (!name.equals("CarryA")) continue;
                player.getInventory().setItem(2, new ItemStack(Items.OAK_PLANKS, 64));
                player.getInventory().selected = 2;
                player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                player.getAbilities().flying = false;
            } else if (kind.equals("glove")) {
                if (!name.equals("CarryA")) continue;
                player.setItemInHand(InteractionHand.OFF_HAND, NetworkFixture.glove());
                player.getInventory().selected = 0;
                player.getAbilities().flying = false;
            } else throw new IllegalArgumentException("Unknown kit " + kind);
            if (!kind.equals("spawner") && !kind.equals("repair")) player.getInventory().selected = 0;
            player.onUpdateAbilities();
            player.inventoryMenu.broadcastChanges();
        }
    }

    private static void seedChest(MinecraftServer server) {
        ServerLevel level = server.overworld();
        BlockPos position = SOURCE.offset(1, 1, 2);
        ServerPlayer owner = actor(server, "CarryA");
        if (!owner.getUUID().equals(PlacementLedger.owner(level, position)) || !(level.getBlockEntity(position) instanceof ChestBlockEntity chest))
            throw new IllegalStateException("Chest must first be placed by the real CarryA client");
        ItemStack diamonds = new ItemStack(Items.DIAMOND, 7);
        diamonds.set(DataComponents.CUSTOM_NAME, Component.literal("House custody payload"));
        CompoundTag identity = new CompoundTag();
        identity.putString("identity", "house-real-client-single-inventory");
        identity.putInt("serial", 324161);
        diamonds.set(DataComponents.CUSTOM_DATA, CustomData.of(identity));
        chest.setItem(0, diamonds);
        chest.setItem(12, new ItemStack(Items.BOOK, 3));
        chest.setChanged();
        level.sendBlockUpdated(position, level.getBlockState(position), level.getBlockState(position), 3);
    }

    private static void seedSpawner(MinecraftServer server) {
        ServerLevel level = server.overworld();
        BlockPos position = DESTINATION.offset(2, 1, 2);
        ServerPlayer owner = actor(server, "CarryA");
        if (!owner.getUUID().equals(PlacementLedger.owner(level, position)) || !(level.getBlockEntity(position) instanceof SpawnerBlockEntity spawner))
            throw new IllegalStateException("Spawner must first be placed by the real Creative CarryA client");
        CompoundTag tag = spawner.saveWithFullMetadata(level.registryAccess());
        CompoundTag spawn = new CompoundTag();
        CompoundTag pig = new CompoundTag();
        pig.putString("id", "minecraft:pig");
        pig.putString("CustomName", "\"House spawner identity\"");
        spawn.put("entity", pig);
        tag.put("SpawnData", spawn);
        CompoundTag sheep = new CompoundTag();
        sheep.putString("id", "minecraft:sheep");
        sheep.putByte("Color", (byte) 10);
        CompoundTag alternate = new CompoundTag();
        alternate.put("entity", sheep);
        CompoundTag weighted = new CompoundTag();
        weighted.putInt("weight", 7);
        weighted.put("data", alternate);
        ListTag potentials = new ListTag();
        potentials.add(weighted);
        tag.put("SpawnPotentials", potentials);
        tag.putShort("Delay", (short) 1200);
        tag.putShort("MinSpawnDelay", (short) 800);
        tag.putShort("MaxSpawnDelay", (short) 1600);
        tag.putShort("RequiredPlayerRange", (short) 1);
        tag.putShort("SpawnCount", (short) 2);
        spawner.loadWithComponents(tag, level.registryAccess());
        spawner.setChanged();
        level.sendBlockUpdated(position, level.getBlockState(position), level.getBlockState(position), 3);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void protectedSpawner(CarryBlockPermissionEvent event) {
        if (denySpawner && event.getState().is(Blocks.SPAWNER)) {
            spawnerDenials++;
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void latePlacement(BlockEvent.EntityPlaceEvent event) {
        if (BlockProtection.isProbing() || !(event.getEntity() instanceof ServerPlayer player)
                || !player.getGameProfile().getName().equals("CarryA")) return;
        realPlacementEvents++;
        if (denyLatePlacement && event.getPos().equals(LATE_VETO)) {
            latePlacementDenials++;
            event.setCanceled(true);
        }
    }

    public static JsonObject snapshot(MinecraftServer server) {
        JsonObject result = NetworkFixture.snapshot(server);
        result.addProperty("houseServerSessionId", SESSION.toString());
        result.addProperty("houseEnabled", CarryConfig.HOUSES.get());
        result.addProperty("houseMaximumBlocks", CarryConfig.HOUSE_CAP.get());
        result.addProperty("houseMaximumAxis", CarryConfig.HOUSE_AXIS.get());
        result.add("sourceHouse", region(server.overworld(), SOURCE));
        result.add("firstHouseDestination", region(server.overworld(), DESTINATION));
        result.add("finalHouseDestination", region(server.overworld(), FINAL_DESTINATION));
        JsonArray floating = new JsonArray();
        for (int x = 0; x < 3; x++) floating.add(cell(server.overworld(), FLOATING.offset(x, 0, 0), new BlockPos(x, 0, 0)));
        result.add("floating", floating);
        result.add("otherPlacerCell", cell(server.overworld(), OTHER_PLACER, OTHER_PLACER.subtract(SOURCE)));
        result.add("lateVetoPosition", position(LATE_VETO));
        result.add("houseDenials", JSON.toJsonTree(Map.of("spawner", spawnerDenials, "latePlacement", latePlacementDenials)));
        result.addProperty("realPlacementEvents", realPlacementEvents);
        result.add("houseTransportMetrics", JSON.toJsonTree(HouseTransport.metrics()));
        result.add("houseControllerMetrics", JSON.toJsonTree(HouseController.metrics(server)));
        // Enumerate the actual server entity stores independently of controller
        // and transport registries. Retain removed entries if an iterable still
        // exposes them; they are exactly the stale add/remove race under test.
        JsonArray trackedBodies = new JsonArray();
        int removedBodies = 0;
        for (ServerLevel level : server.getAllLevels()) for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof HouseBodyEntity body)) continue;
            JsonObject item = new JsonObject();
            item.addProperty("id", body.getId());
            item.addProperty("uuid", body.getStringUUID());
            item.addProperty("token", body.token() == null ? null : body.token().toString());
            item.addProperty("removed", body.isRemoved());
            item.addProperty("frozen", body.frozen());
            item.addProperty("revision", body.revision());
            item.addProperty("dimension", level.dimension().location().toString());
            item.add("origin", vector(body.position()));
            trackedBodies.add(item);
            if (body.isRemoved()) removedBodies++;
        }
        result.add("worldTrackedHouseBodies", trackedBodies);
        result.addProperty("worldTrackedHouseBodyCount", trackedBodies.size());
        result.addProperty("worldTrackedRemovedHouseBodyCount", removedBodies);
        result.addProperty("worldTrackedHouseBodyScope", "All ServerLevel.getAllEntities iterables; includes removed entries if exposed; independent of controller and transport registries");
        JsonObject houses = new JsonObject();
        for (String name : List.of("CarryA", "CarryB")) {
            ServerPlayer player = server.getPlayerList().getPlayerByName(name);
            if (player == null) continue;
            JsonObject state = new JsonObject();
            state.addProperty("gameMode", player.gameMode.getGameModeForPlayer().getName());
            state.addProperty("flying", player.getAbilities().flying);
            state.addProperty("onGround", player.onGround());
            state.addProperty("fallDistance", player.fallDistance);
            state.addProperty("supportedByHouse", HouseCollisions.supports(player));
            state.add("network", JSON.toJsonTree(HouseNetwork.observe(player)));
            state.addProperty("offhand", BuiltInRegistries.ITEM.getKey(player.getOffhandItem().getItem()).toString());
            int diamonds = 0;
            JsonArray diamondPayloads = new JsonArray();
            for (ItemStack stack : player.getInventory().items) if (stack.is(Items.DIAMOND)) {
                diamonds += stack.getCount();
                JsonObject payload = new JsonObject();
                payload.addProperty("count", stack.getCount());
                payload.addProperty("name", stack.getHoverName().getString());
                CustomData data = stack.get(DataComponents.CUSTOM_DATA);
                if (data != null) {
                    CompoundTag identity = data.copyTag();
                    payload.addProperty("identity", identity.getString("identity"));
                    payload.addProperty("serial", identity.getInt("serial"));
                }
                diamondPayloads.add(payload);
            }
            state.addProperty("inventoryDiamonds", diamonds);
            state.add("inventoryDiamondPayloads", diamondPayloads);
            state.addProperty("menuSlots", player.containerMenu.slots.size());
            state.addProperty("hasCustody", AssemblyCustodyService.hasCustody(player));
            state.addProperty("hasSpawner", AssemblyCustodyService.hasSpawner(player));
            HouseSelection.candidate(player).ifPresent(candidate -> state.add("candidate", candidate(candidate)));
            JsonArray selected = new JsonArray();
            HouseSelection.selected(player).forEach(pos -> selected.add(position(pos)));
            state.add("selected", selected);
            AssemblyCustodyService.status(player).ifPresent(custody -> {
                lastToken = custody.token();
                JsonObject view = new JsonObject();
                view.addProperty("token", custody.token().toString());
                view.addProperty("owner", custody.owner().toString());
                view.addProperty("phase", custody.phase().name());
                view.addProperty("dimension", custody.dimension().location().toString());
                view.add("sourceOrigin", position(custody.sourceOrigin()));
                custody.destinationOrigin().ifPresent(pos -> view.add("destinationOrigin", position(pos)));
                view.add("lastSafeOrigin", vector(custody.lastSafeOrigin()));
                view.add("size", position(custody.size()));
                view.addProperty("blockCount", custody.blockCount());
                view.addProperty("containsSpawner", custody.containsSpawner());
                view.addProperty("recoveryReason", custody.recoveryReason());
                state.add("custody", view);
            });
            JsonObject claims = new JsonObject();
            claims.add("source", JSON.toJsonTree(OpacAdapter.inspectClaim(player, server.overworld(), SOURCE)));
            claims.add("overheadStart", JSON.toJsonTree(OpacAdapter.inspectClaim(player, server.overworld(), new BlockPos(-1, 68, 3))));
            claims.add("firstDestination", JSON.toJsonTree(OpacAdapter.inspectClaim(player, server.overworld(), DESTINATION)));
            claims.add("finalDestination", JSON.toJsonTree(OpacAdapter.inspectClaim(player, server.overworld(), FINAL_DESTINATION)));
            state.add("claims", claims);
            houses.add(name, state);
        }
        result.add("houses", houses);
        if (lastToken != null) {
            result.addProperty("observedHouseToken", lastToken.toString());
            HouseController.body(server, lastToken).ifPresent(body -> {
                JsonObject view = new JsonObject();
                view.addProperty("uuid", body.getStringUUID());
                view.addProperty("token", body.token().toString());
                view.addProperty("owner", body.owner().toString());
                view.addProperty("frozen", body.frozen());
                view.addProperty("revision", body.revision());
                view.add("origin", vector(body.position()));
                view.add("cells", blocks(body.cells()));
                view.add("occupants", JSON.toJsonTree(HouseTransport.memberIds(body)));
                result.add("houseBodyEntity", view);
            });
            AssemblyCustodyService.bodyView(server, lastToken).ifPresent(body -> {
                JsonObject view = new JsonObject();
                view.addProperty("token", body.token().toString());
                view.addProperty("owner", body.owner().toString());
                view.addProperty("dimension", body.dimension().location().toString());
                view.add("origin", vector(body.origin()));
                view.add("size", position(body.size()));
                view.addProperty("containsSpawner", body.containsSpawner());
                view.add("cells", blocks(body.cells()));
                result.add("houseBodyView", view);
            });
        }
        return result;
    }

    private static JsonObject candidate(AssemblyCustodyService.CandidateView candidate) {
        JsonObject result = new JsonObject();
        result.addProperty("candidateId", candidate.candidateId().toString());
        result.addProperty("dimension", candidate.dimension().location().toString());
        result.add("sourceOrigin", position(candidate.sourceOrigin()));
        result.add("size", position(candidate.size()));
        result.addProperty("blockCount", candidate.blockCount());
        result.addProperty("estimatedPickupTicks", candidate.estimatedPickupTicks());
        result.addProperty("containsSpawner", candidate.containsSpawner());
        result.add("cells", blocks(candidate.cells()));
        return result;
    }

    private static JsonArray blocks(List<AssemblyCustodyService.HouseBlock> cells) {
        JsonArray result = new JsonArray();
        for (var cell : cells) {
            JsonObject row = new JsonObject();
            row.add("offset", position(cell.offset()));
            row.addProperty("block", BuiltInRegistries.BLOCK.getKey(cell.state().getBlock()).toString());
            row.addProperty("state", cell.state().toString());
            result.add(row);
        }
        return result;
    }

    private static JsonArray region(ServerLevel level, BlockPos origin) {
        JsonArray result = new JsonArray();
        for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
            BlockPos offset = new BlockPos(x, y, z);
            result.add(cell(level, origin.offset(offset), offset));
        }
        return result;
    }

    private static JsonObject cell(ServerLevel level, BlockPos position, BlockPos offset) {
        JsonObject result = new JsonObject();
        result.add("position", position(position));
        result.add("offset", position(offset));
        var state = level.getBlockState(position);
        result.addProperty("block", BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        result.addProperty("state", state.toString());
        UUID owner = PlacementLedger.owner(level, position);
        result.addProperty("owner", owner == null ? null : owner.toString());
        BlockEntity entity = level.getBlockEntity(position);
        if (entity != null) {
            result.addProperty("fingerprint", fingerprint(entity, level));
            if (BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals("carryeverything:custody_reservation")) {
                CompoundTag witness = entity.saveWithFullMetadata(level.registryAccess());
                if (witness.hasUUID("token")) result.addProperty("reservationToken", witness.getUUID("token").toString());
                if (witness.hasUUID("receipt")) result.addProperty("reservationReceipt", witness.getUUID("receipt").toString());
                result.addProperty("reservationRole", witness.getString("role"));
                result.addProperty("reservationIndex", witness.getInt("cell"));
            }
        }
        if (entity instanceof ChestBlockEntity chest) {
            int diamonds = 0;
            for (int slot = 0; slot < chest.getContainerSize(); slot++) if (chest.getItem(slot).is(Items.DIAMOND)) diamonds += chest.getItem(slot).getCount();
            result.addProperty("diamonds", diamonds);
        }
        return result;
    }

    private static String fingerprint(BlockEntity entity, ServerLevel level) {
        CompoundTag tag = entity.saveWithFullMetadata(level.registryAccess());
        tag.remove("x"); tag.remove("y"); tag.remove("z");
        if (tag.contains("NeoForgeData", 10)) {
            CompoundTag bookkeeping = tag.getCompound("NeoForgeData");
            bookkeeping.remove("carryeverything.placement_stamp");
            bookkeeping.remove("carryeverything:placement_receipt");
            if (bookkeeping.isEmpty()) tag.remove("NeoForgeData");
        }
        return tag.toString();
    }

    private static JsonObject position(BlockPos pos) {
        JsonObject result = new JsonObject();
        result.addProperty("x", pos.getX()); result.addProperty("y", pos.getY()); result.addProperty("z", pos.getZ());
        return result;
    }

    private static JsonObject vector(Vec3 pos) {
        JsonObject result = new JsonObject();
        result.addProperty("x", pos.x); result.addProperty("y", pos.y); result.addProperty("z", pos.z);
        return result;
    }
}
