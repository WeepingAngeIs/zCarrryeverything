package dev.anya.carryeverything.test;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.anya.carryeverything.block.BlockCarryService;
import dev.anya.carryeverything.block.CarryBlockPermissionEvent;
import dev.anya.carryeverything.block.FtbChunksAdapter;
import dev.anya.carryeverything.carry.CarryManager;
import dev.anya.carryeverything.carry.SafeGround;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.fml.ModList;

/**
 * World preparation and observations only. The Node probe sends the gameplay
 * actions over real TCP connections; this class never manufactures a passing
 * interaction, mines the tested block, or directly attaches a tested rider.
 */
public final class NetworkFixture {
    private static final Gson JSON = new Gson();
    private static final String[] NAMES = {"CarryA", "CarryB", "CarryC", "CarryD"};
    private static final Map<String, UUID> FIXTURES = new LinkedHashMap<>();
    private static final List<UUID> STRESS = new ArrayList<>();
    private static final Map<String, Integer> LOGINS = new HashMap<>();
    private static final Map<String, Integer> LOGOUTS = new HashMap<>();
    private static final Set<BlockPos> DENY_PICKUP = new HashSet<>();
    private static final Set<BlockPos> DENY_BREAK = new HashSet<>();
    private static final Set<BlockPos> DENY_PLACE = new HashSet<>();
    public static final BlockPos SOURCE = new BlockPos(2, 65, 0);
    public static final BlockPos DESTINATION = new BlockPos(4, 65, 0);
    public static final BlockPos DOOR = new BlockPos(5, 65, 0);
    public static final BlockPos FTB_OUTSIDE_SOURCE = new BlockPos(-2, 65, 3);
    public static final BlockPos FTB_CLAIMED_DESTINATION = new BlockPos(0, 65, 3);
    private static BlockPos minePosition;
    private static String expectedChest;
    private static String expectedSpawner;
    private static String stage = "none";
    private static boolean denyTravel;
    private static int travelDenials, entityDenials, pickupDenials, breakDenials, placeDenials;

    private NetworkFixture() {}

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("carrytest")
                .requires(source -> source.hasPermission(4) && Boolean.getBoolean("carryeverything.ci"))
                .then(Commands.literal("setup").then(Commands.argument("stage", StringArgumentType.word())
                        .executes(ctx -> runSetup(ctx.getSource(), StringArgumentType.getString(ctx, "stage")))))
                .then(Commands.literal("snapshot").executes(ctx -> emit(ctx.getSource(), snapshot(ctx.getSource().getServer()))))
                .then(Commands.literal("deny")
                        .then(Commands.argument("kind", StringArgumentType.word())
                                .then(Commands.argument("enabled", BoolArgumentType.bool())
                                        .executes(ctx -> setDenial(ctx.getSource(), StringArgumentType.getString(ctx, "kind"),
                                                BoolArgumentType.getBool(ctx, "enabled"))))))
                .then(Commands.literal("metrics-reset").executes(ctx -> {
                    CarryManager.get(ctx.getSource().getServer()).resetMetrics();
                    return emit(ctx.getSource(), status("metrics-reset"));
                })));
    }

    private static int runSetup(CommandSourceStack source, String requested) {
        try {
            prepare(source.getServer(), requested);
            JsonObject result = status("setup:" + requested);
            result.add("snapshot", snapshot(source.getServer()));
            return emit(source, result);
        } catch (Exception error) {
            JsonObject result = new JsonObject();
            result.addProperty("error", error.toString());
            emit(source, result);
            return 0;
        }
    }

    private static JsonObject status(String action) {
        JsonObject result = new JsonObject();
        result.addProperty("ok", true);
        result.addProperty("action", action);
        return result;
    }

    private static int emit(CommandSourceStack source, JsonObject data) {
        source.sendSuccess(() -> Component.literal("CARRYTEST_JSON " + JSON.toJson(data)), false);
        return data.has("error") ? 0 : 1;
    }

    public static ItemStack glove() {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("carryeverything", "carry_glove")));
    }

    private static ServerPlayer actor(MinecraftServer server, String name) {
        ServerPlayer player = server.getPlayerList().getPlayerByName(name);
        if (player == null) throw new IllegalStateException("Expected logged-in player " + name);
        if (player instanceof FakePlayer) throw new IllegalStateException("Network fixture received a FakePlayer");
        return player;
    }

    private static void prepare(MinecraftServer server, String requested) {
        CarryManager manager = CarryManager.get(server);
        if (requested.equals("spawner-configure")) {
            ServerLevel level = server.overworld();
            if (!(level.getBlockEntity(SOURCE) instanceof SpawnerBlockEntity spawner)) {
                throw new IllegalStateException("Place the spawner through a client packet first");
            }
            CompoundTag tag = spawner.saveWithFullMetadata(level.registryAccess());
            tag.putShort("Delay", (short) 1200);
            tag.putShort("MinSpawnDelay", (short) 800);
            tag.putShort("MaxSpawnDelay", (short) 1600);
            tag.putShort("RequiredPlayerRange", (short) 1);
            tag.putShort("SpawnCount", (short) 2);
            CompoundTag spawn = new CompoundTag();
            CompoundTag pig = new CompoundTag();
            pig.putString("id", "minecraft:pig");
            pig.putString("CustomName", "\"Carry CI spawner pig\"");
            spawn.put("entity", pig);
            tag.put("SpawnData", spawn);
            ListTag potentials = new ListTag();
            CompoundTag entry = new CompoundTag();
            entry.putInt("weight", 7);
            CompoundTag data = new CompoundTag();
            CompoundTag sheep = new CompoundTag();
            sheep.putString("id", "minecraft:sheep");
            sheep.putByte("Color", (byte) 10);
            data.put("entity", sheep);
            entry.put("data", data);
            potentials.add(entry);
            tag.put("SpawnPotentials", potentials);
            spawner.loadWithComponents(tag, level.registryAccess());
            spawner.setChanged();
            expectedSpawner = fingerprint(spawner, level);
            actor(server, "CarryA").getInventory().setItem(0, glove());
            actor(server, "CarryA").inventoryMenu.broadcastChanges();
            return;
        }
        if (requested.equals("spawner-creative") || requested.equals("spawner-survival")) {
            actor(server, "CarryA").setGameMode(requested.endsWith("creative") ? GameType.CREATIVE : GameType.SURVIVAL);
            return;
        }
        if (requested.equals("mining")) {
            ServerPlayer rider = actor(server, "CarryB");
            Vec3 eyes = rider.getEyePosition();
            minePosition = BlockPos.containing(eyes.x + 1.25, eyes.y - 0.2, eyes.z);
            rider.serverLevel().setBlock(minePosition, Blocks.STONE.defaultBlockState(), 3);
            return;
        }
        if (requested.equals("food")) {
            ServerPlayer rider = actor(server, "CarryB");
            rider.getFoodData().setFoodLevel(6);
            rider.getFoodData().setSaturation(0);
            rider.getInventory().setItem(2, new ItemStack(Items.BREAD, 4));
            rider.getInventory().setItem(3, new ItemStack(Items.APPLE, 5));
            rider.inventoryMenu.broadcastChanges();
            return;
        }
        if (requested.equals("close-door")) {
            ServerLevel level = server.overworld();
            if (level.getBlockState(DOOR).getBlock() instanceof DoorBlock) {
                level.setBlock(DOOR, level.getBlockState(DOOR).setValue(DoorBlock.OPEN, false), 3);
                level.setBlock(DOOR.above(), level.getBlockState(DOOR.above()).setValue(DoorBlock.OPEN, false), 3);
            }
            return;
        }
        reset(server);
        stage = requested;
        ServerLevel level = server.overworld();
        clearArena(level);
        manager.configure(new CarryManager.Rules(requested.equals("stress") ? 100 : 16, 100,
                true, true, true, 4, 8, List.of(),
                List.of("minecraft:ender_dragon", "minecraft:wither"), 0.08F));
        server.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        server.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        level.setDayTime(6000);
        level.setDefaultSpawnPos(new BlockPos(0, 65, 0), 0);
        boolean blockStage = requested.startsWith("block-") || requested.equals("ftb-outside");
        for (int i = 0; i < NAMES.length; i++) {
            ServerPlayer player = actor(server, NAMES[i]);
            player.setGameMode(GameType.SURVIVAL);
            player.getAttribute(Attributes.SCALE).setBaseValue(
                    requested.equals("tree") && i == 0 ? 0.5 : requested.equals("tree") && i == 1 ? 1.25 : 1.0);
            double x = i == 0 ? 0.5 : blockStage ? 6.5 + i * 2 : i == 3 ? -0.8 : 0.5 + i * 1.3;
            player.teleportTo(level, x, 65, 0.5, Set.of(), 0, 0);
            player.setDeltaMovement(Vec3.ZERO);
            player.setHealth(player.getMaxHealth());
            player.getFoodData().setFoodLevel(20);
            player.getFoodData().setSaturation(5);
            player.getInventory().clearContent();
            player.getInventory().setItem(0, glove());
            player.getInventory().setItem(1, new ItemStack(Items.DIAMOND_PICKAXE));
            player.getInventory().setItem(2, new ItemStack(Items.BREAD, 4));
            player.getInventory().setItem(3, new ItemStack(Items.APPLE, 5));
            player.getInventory().selected = 0;
            player.inventoryMenu.broadcastChanges();
        }
        if (requested.equals("ftb-outside")) {
            actor(server, "CarryB").teleportTo(level, -3.5, 65, 3.5, Set.of(), 0, 0);
        }
        switch (requested) {
            case "tree", "logout", "death", "reset" -> { }
            case "entity", "entity-denied" -> {
                Pig pig = EntityType.PIG.create(level);
                if (pig == null) throw new IllegalStateException("Could not create vanilla pig");
                pig.moveTo(2.0, 65, 0.5, 0, 0);
                pig.setNoAi(true);
                pig.addTag("carry-ci");
                if (requested.equals("entity-denied")) pig.addTag("carry-ci-denied");
                level.addFreshEntity(pig);
                FIXTURES.put("vanilla", pig.getUUID());
            }
            case "modded-entity" -> {
                CarryTestMod.FixturePig pig = spawnFixture(level, 2.0, 65, 0.5);
                FIXTURES.put("modded", pig.getUUID());
            }
            case "door" -> {
                for (int y = 65; y <= 70; y++) for (int z = -5; z <= 5; z++) {
                    if (z == 0 && y <= 66) continue;
                    level.setBlock(new BlockPos(5, y, z), Blocks.STONE.defaultBlockState(), 3);
                }
                var bottom = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.EAST)
                        .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER).setValue(DoorBlock.OPEN, false);
                level.setBlock(DOOR, bottom, 3);
                level.setBlock(DOOR.above(), bottom.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 3);
                actor(server, "CarryA").getAttribute(Attributes.SCALE).setBaseValue(0.5);
                CarryTestMod.FixturePig pig = spawnFixture(level, 2.0, 65, 0.5);
                FIXTURES.put("door-rider", pig.getUUID());
            }
            case "portal", "portal-blocked" -> {
                ServerLevel nether = server.getLevel(Level.NETHER);
                if (nether == null) throw new IllegalStateException("Nether is absent");
                clearArena(nether);
                portal(level, 12);
                portal(nether, 2);
                denyTravel = requested.equals("portal-blocked");
            }
            case "block-chest", "block-denied", "block-place-denied", "block-break-denied", "ftb-outside" -> {
                BlockPos chestPosition = requested.equals("ftb-outside") ? FTB_OUTSIDE_SOURCE : SOURCE;
                level.setBlock(chestPosition, Blocks.CHEST.defaultBlockState(), 3);
                ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(chestPosition);
                ItemStack diamonds = new ItemStack(Items.DIAMOND, 7);
                diamonds.set(DataComponents.CUSTOM_NAME, Component.literal("Carry CI payload"));
                CompoundTag identity = new CompoundTag();
                identity.putString("identity", "carry-ci-same-filled-chest");
                identity.putInt("serial", 104729);
                diamonds.set(DataComponents.CUSTOM_DATA, CustomData.of(identity));
                chest.setItem(0, diamonds);
                chest.setItem(12, new ItemStack(Items.BOOK, 3));
                chest.setChanged();
                expectedChest = fingerprint(chest, level);
                if (requested.equals("block-denied")) DENY_PICKUP.add(SOURCE);
                if (requested.equals("block-break-denied")) DENY_BREAK.add(SOURCE);
                if (requested.equals("block-place-denied")) DENY_PLACE.add(DESTINATION);
            }
            case "block-bedrock" -> level.setBlock(SOURCE, Blocks.BEDROCK.defaultBlockState(), 3);
            case "block-spawner-place" -> {
                ServerPlayer player = actor(server, "CarryA");
                player.setGameMode(GameType.CREATIVE);
                player.getInventory().setItem(0, new ItemStack(Items.SPAWNER, 1));
                player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                player.inventoryMenu.broadcastChanges();
            }
            case "block-unknown-spawner" -> {
                level.setBlock(SOURCE, Blocks.SPAWNER.defaultBlockState(), 3);
                actor(server, "CarryA").setGameMode(GameType.CREATIVE);
            }
            case "block-obsidian", "block-wrong-tool" -> {
                level.setBlock(SOURCE, Blocks.OBSIDIAN.defaultBlockState(), 3);
                ServerPlayer player = actor(server, "CarryA");
                player.getInventory().setItem(0, new ItemStack(requested.equals("block-wrong-tool")
                        ? Items.WOODEN_PICKAXE : Items.DIAMOND_PICKAXE));
                player.setItemInHand(InteractionHand.OFF_HAND, glove());
                player.inventoryMenu.broadcastChanges();
            }
            case "stress" -> {
                for (int i = 0; i < 102; i++) {
                    CarryTestMod.FixturePig pig = spawnFixture(level, 0.5, 65, 4.5);
                    STRESS.add(pig.getUUID());
                }
            }
            default -> throw new IllegalArgumentException("Unknown stage " + requested);
        }
    }

    private static CarryTestMod.FixturePig spawnFixture(ServerLevel level, double x, double y, double z) {
        CarryTestMod.FixturePig pig = CarryTestMod.FIXTURE_PIG.get().create(level);
        if (pig == null) throw new IllegalStateException("Could not create registered fixture pig");
        pig.moveTo(x, y, z, 0, 0);
        pig.setNoAi(true);
        pig.addTag("carry-ci");
        if (!level.addFreshEntity(pig)) throw new IllegalStateException("Fixture entity addition rejected");
        return pig;
    }

    private static void reset(MinecraftServer server) {
        CarryManager manager = CarryManager.get(server);
        for (String name : NAMES) {
            ServerPlayer player = server.getPlayerList().getPlayerByName(name);
            if (player != null) {
                BlockCarryService.cancelPickup(player);
                BlockCarryService.recover(player);
                manager.detachAffected(player, false);
            }
        }
        List<Entity> remove = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) for (Entity entity : level.getAllEntities()) {
            if (entity.getTags().contains("carry-ci")) remove.add(entity);
        }
        for (Entity entity : remove) {
            manager.detachAffected(entity, false);
            entity.discard();
        }
        FIXTURES.clear();
        STRESS.clear();
        DENY_PICKUP.clear();
        DENY_BREAK.clear();
        DENY_PLACE.clear();
        denyTravel = false;
        expectedChest = null;
        expectedSpawner = null;
        minePosition = null;
        travelDenials = entityDenials = pickupDenials = breakDenials = placeDenials = 0;
    }

    private static void clearArena(ServerLevel level) {
        for (int x = -16; x <= 31; x++) for (int z = -8; z <= 8; z++) {
            level.setBlock(new BlockPos(x, 64, z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
            for (int y = 65; y <= 73; y++) level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 2);
        }
    }

    private static void portal(ServerLevel level, int x) {
        for (int y = 64; y <= 72; y++) for (int z = -1; z <= 3; z++) {
            boolean frame = y == 64 || y == 72 || z == -1 || z == 3;
            level.setBlock(new BlockPos(x, y, z), frame ? Blocks.OBSIDIAN.defaultBlockState()
                    : Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, Direction.Axis.Z), 2);
        }
    }

    private static int setDenial(CommandSourceStack source, String kind, boolean enabled) {
        switch (kind) {
            case "travel" -> denyTravel = enabled;
            case "pickup" -> { if (enabled) DENY_PICKUP.add(SOURCE); else DENY_PICKUP.remove(SOURCE); }
            case "break" -> { if (enabled) DENY_BREAK.add(SOURCE); else DENY_BREAK.remove(SOURCE); }
            case "place" -> { if (enabled) DENY_PLACE.add(DESTINATION); else DENY_PLACE.remove(DESTINATION); }
            default -> throw new IllegalArgumentException("Unknown denial " + kind);
        }
        return emit(source, status("deny:" + kind + ":" + enabled));
    }

    private static String fingerprint(BlockEntity entity, ServerLevel level) {
        CompoundTag tag = entity.saveWithFullMetadata(level.registryAccess());
        tag.remove("x"); tag.remove("y"); tag.remove("z");
        if (tag.contains("NeoForgeData", 10)) {
            CompoundTag persistent = tag.getCompound("NeoForgeData");
            persistent.remove("carryeverything:placement_receipt");
            persistent.remove("carryeverything.placement_stamp");
            if (persistent.isEmpty()) tag.remove("NeoForgeData");
        }
        return tag.toString();
    }

    private static JsonObject entityState(Entity entity, CarryManager manager) {
        JsonObject result = new JsonObject();
        result.addProperty("uuid", entity.getStringUUID());
        result.addProperty("id", entity.getId());
        result.addProperty("type", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
        result.addProperty("dimension", entity.level().dimension().location().toString());
        result.addProperty("x", entity.getX()); result.addProperty("y", entity.getY()); result.addProperty("z", entity.getZ());
        result.addProperty("yaw", entity.getYRot()); result.addProperty("pitch", entity.getXRot());
        result.addProperty("eyeY", entity.getEyeY());
        result.addProperty("alive", entity.isAlive());
        result.addProperty("removed", entity.isRemoved());
        result.addProperty("passenger", entity.isPassenger());
        result.addProperty("carried", manager.isCarried(entity));
        UUID parent = manager.carrierOf(entity);
        result.addProperty("carrier", parent == null ? null : parent.toString());
        var slot = manager.slotOf(entity);
        result.addProperty("seat", slot == null ? null : slot.name());
        result.addProperty("clear", entity.level() instanceof ServerLevel level && SafeGround.clear(level, entity, entity.position()));
        result.addProperty("safeGround", entity.level() instanceof ServerLevel level && SafeGround.safe(level, entity, entity.position()));
        if (entity instanceof LivingEntity living) result.addProperty("health", living.getHealth());
        return result;
    }

    public static JsonObject snapshot(MinecraftServer server) {
        CarryManager manager = CarryManager.get(server);
        JsonObject result = new JsonObject();
        result.addProperty("stage", stage);
        result.addProperty("tick", server.getTickCount());
        result.addProperty("edgeCount", manager.totalEdges());
        JsonObject actors = new JsonObject();
        for (String name : NAMES) {
            ServerPlayer player = server.getPlayerList().getPlayerByName(name);
            if (player == null) continue;
            JsonObject item = entityState(player, manager);
            item.addProperty("realPlayer", !(player instanceof FakePlayer));
            item.addProperty("scale", player.getAttributeValue(Attributes.SCALE));
            item.addProperty("food", player.getFoodData().getFoodLevel());
            item.addProperty("selected", player.getInventory().selected);
            item.addProperty("allow", player.getPersistentData().getBoolean(CarryManager.ALLOW_KEY));
            item.addProperty("shoulders", player.getPersistentData().getBoolean(CarryManager.SHOULDERS_KEY));
            item.addProperty("heldBlock", BlockCarryService.hasBlock(player));
            JsonArray inventory = new JsonArray();
            for (int slot = 0; slot < 9; slot++) {
                ItemStack stack = player.getInventory().getItem(slot);
                JsonObject stackInfo = new JsonObject();
                stackInfo.addProperty("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
                stackInfo.addProperty("count", stack.getCount());
                inventory.add(stackInfo);
            }
            item.add("inventory", inventory);
            item.addProperty("logins", LOGINS.getOrDefault(name, 0));
            item.addProperty("logouts", LOGOUTS.getOrDefault(name, 0));
            actors.add(name, item);
        }
        result.add("actors", actors);
        JsonObject fixtures = new JsonObject();
        for (var entry : FIXTURES.entrySet()) {
            Entity entity = find(server, entry.getValue());
            if (entity != null) fixtures.add(entry.getKey(), entityState(entity, manager));
        }
        result.add("fixtures", fixtures);
        JsonArray stress = new JsonArray();
        int liveStress = 0;
        for (UUID id : STRESS) {
            stress.add(id.toString());
            Entity entity = find(server, id);
            if (entity != null && entity.isAlive()) liveStress++;
        }
        result.add("stressEntities", stress);
        result.addProperty("liveStressEntities", liveStress);
        result.add("metrics", JSON.toJsonTree(manager.metrics()));
        result.add("source", blockState(server.overworld(), SOURCE));
        result.add("destination", blockState(server.overworld(), DESTINATION));
        result.add("door", blockState(server.overworld(), DOOR));
        result.add("outsideSource", blockState(server.overworld(), FTB_OUTSIDE_SOURCE));
        result.add("claimedDestination", blockState(server.overworld(), FTB_CLAIMED_DESTINATION));
        if (expectedChest != null) result.addProperty("expectedChest", expectedChest);
        if (expectedSpawner != null) result.addProperty("expectedSpawner", expectedSpawner);
        if (minePosition != null) {
            result.add("mine", blockState(server.overworld(), minePosition));
            result.add("minePosition", JSON.toJsonTree(Map.of("x", minePosition.getX(), "y", minePosition.getY(), "z", minePosition.getZ())));
        }
        result.add("denials", JSON.toJsonTree(Map.of("travel", travelDenials, "entity", entityDenials,
                "pickup", pickupDenials, "break", breakDenials, "place", placeDenials)));
        int seats = 0;
        for (ServerLevel level : server.getAllLevels()) for (Entity entity : level.getAllEntities()) {
            ResourceLocation type = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            if (type.getNamespace().equals("carryeverything") && type.getPath().equals("seat") && !entity.isRemoved()) seats++;
        }
        result.addProperty("liveSeatEntities", seats);
        if (ModList.get().isLoaded("ftbchunks")) {
            JsonObject ftb = new JsonObject();
            JsonObject versions = new JsonObject();
            for (String mod : List.of("ftbchunks", "ftbteams", "ftblibrary", "architectury")) {
                ModList.get().getModContainerById(mod).ifPresent(container ->
                        versions.addProperty(mod, container.getModInfo().getVersion().toString()));
            }
            ftb.add("versions", versions);
            JsonObject permissions = new JsonObject();
            for (String name : NAMES) {
                ServerPlayer player = server.getPlayerList().getPlayerByName(name);
                if (player == null) continue;
                JsonObject policy = new JsonObject();
                policy.add("source", JSON.toJsonTree(FtbChunksAdapter.inspectClaim(player, server.overworld(), SOURCE)));
                policy.add("outsideSource", JSON.toJsonTree(FtbChunksAdapter.inspectClaim(player, server.overworld(), FTB_OUTSIDE_SOURCE)));
                policy.add("claimedDestination", JSON.toJsonTree(FtbChunksAdapter.inspectClaim(player, server.overworld(), FTB_CLAIMED_DESTINATION)));
                permissions.add(name, policy);
            }
            ftb.add("players", permissions);
            result.add("ftb", ftb);
        }
        return result;
    }

    private static Entity find(MinecraftServer server, UUID id) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(id);
            if (entity != null) return entity;
        }
        return null;
    }

    private static JsonObject blockState(ServerLevel level, BlockPos pos) {
        JsonObject result = new JsonObject();
        var state = level.getBlockState(pos);
        result.addProperty("block", BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        result.addProperty("state", state.toString());
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity != null) result.addProperty("fingerprint", fingerprint(entity, level));
        return result;
    }

    @SubscribeEvent
    public static void loggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        String name = event.getEntity().getGameProfile().getName();
        LOGINS.merge(name, 1, Integer::sum);
    }

    @SubscribeEvent
    public static void loggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        String name = event.getEntity().getGameProfile().getName();
        LOGOUTS.merge(name, 1, Integer::sum);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void denyEntity(PlayerInteractEvent.EntityInteract event) {
        if (event.getTarget().getTags().contains("carry-ci-denied")) {
            event.setCanceled(true);
            entityDenials++;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void denyPickup(CarryBlockPermissionEvent event) {
        if (event.getOperation() == CarryBlockPermissionEvent.Operation.PICKUP && DENY_PICKUP.contains(event.getPos())) {
            event.setCanceled(true);
            pickupDenials++;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void denyBreak(BlockEvent.BreakEvent event) {
        if (DENY_BREAK.contains(event.getPos())) {
            event.setCanceled(true);
            breakDenials++;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void denyPlace(BlockEvent.EntityPlaceEvent event) {
        if (DENY_PLACE.contains(event.getPos())) {
            event.setCanceled(true);
            placeDenials++;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void denyTravel(EntityTravelToDimensionEvent event) {
        if (denyTravel && event.getEntity() instanceof ServerPlayer player
                && player.getGameProfile().getName().equals("CarryC")) {
            event.setCanceled(true);
            travelDenials++;
        }
    }
}
