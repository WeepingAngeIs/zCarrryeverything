package dev.anya.carryeverything.test;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.anya.carryeverything.block.BlockCarryService;
import dev.anya.carryeverything.block.CarryBlockPermissionEvent;
import dev.anya.carryeverything.block.ClaimProtection;
import dev.anya.carryeverything.block.FtbChunksAdapter;
import dev.anya.carryeverything.block.OpacAdapter;
import dev.anya.carryeverything.carry.CarryManager;
import dev.anya.carryeverything.carry.SafeGround;
import dev.anya.carryeverything.house.PlacementLedger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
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
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.fml.ModList;

/**
 * World preparation and observations only. The Node probe sends the gameplay
 * actions over real TCP connections; this class never manufactures a passing
 * interaction, mines the tested block, or directly attaches a tested rider.
 */
public final class NetworkFixture {
    private static final Gson JSON = new Gson();
    private static final UUID SERVER_SESSION_ID = UUID.randomUUID();
    private static final String[] NAMES = {"CarryA", "CarryB", "CarryC", "CarryD"};
    private static final Map<String, UUID> FIXTURES = new LinkedHashMap<>();
    private static final List<UUID> STRESS = new ArrayList<>();
    private static final List<List<UUID>> STRESS_GROUPS = new ArrayList<>();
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
    private static boolean denySecondTravel;
    private static int memberNetherTravelAttempts;
    private static int travelDenials, entityDenials, pickupDenials, breakDenials, placeDenials;
    private static int sizeObservedTicks, sizeSeatedTicks, sizeCollisionTicks, sizeHazardTicks, sizeNoPhysicsTicks;
    private static float sizeCarrierMinimumHealth, sizePassengerMinimumHealth;
    private static JsonObject sizeFirstUnsafe;
    private static int branchObservedTicks, branchCollisionTicks, branchHazardTicks, branchNoPhysicsTicks;
    private static final Map<String, Float> branchMinimumHealth = new LinkedHashMap<>();
    private static JsonObject branchFirstUnsafe;
    private static final Map<String, Integer> HANDOFF_INTERACTIONS = new LinkedHashMap<>();
    private static final List<JsonObject> NATIVE_BLOCK_INTERACTIONS = new ArrayList<>();
    private static final Map<MinecraftServer, ServerPhaseTiming> SERVER_PHASE_TIMINGS = new WeakHashMap<>();

    private static final class ServerPhaseTiming {
        final long[] nanos = new long[100];
        long startedNanos;
        long observedTicks;
        int startedTick = -1;
        int lastCompletedTick = -1;
    }

    private NetworkFixture() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void serverPhaseStart(ServerTickEvent.Pre event) {
        ServerPhaseTiming timing = SERVER_PHASE_TIMINGS.computeIfAbsent(event.getServer(), ignored -> new ServerPhaseTiming());
        timing.startedTick = event.getServer().getTickCount();
        timing.startedNanos = System.nanoTime();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void serverPhaseEnd(ServerTickEvent.Post event) {
        ServerPhaseTiming timing = SERVER_PHASE_TIMINGS.get(event.getServer());
        if (timing == null || timing.startedNanos == 0 || timing.startedTick != event.getServer().getTickCount()) return;
        timing.nanos[(int) (timing.observedTicks % timing.nanos.length)] = System.nanoTime() - timing.startedNanos;
        timing.observedTicks++;
        timing.lastCompletedTick = timing.startedTick;
        timing.startedNanos = 0;
    }

    /** Independent post-tick physical observations for the narrowly scoped size scenario. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void observeControlledSize(ServerTickEvent.Post event) {
        if (!stage.startsWith("real-client-size-")) return;
        ServerPlayer carrier = event.getServer().getPlayerList().getPlayerByName("CarryA");
        ServerPlayer passenger = event.getServer().getPlayerList().getPlayerByName("CarryB");
        if (carrier == null || passenger == null) return;
        sizeObservedTicks++;
        if (passenger.isPassenger()) sizeSeatedTicks++;
        sizeCarrierMinimumHealth = Math.min(sizeCarrierMinimumHealth, carrier.getHealth());
        sizePassengerMinimumHealth = Math.min(sizePassengerMinimumHealth, passenger.getHealth());
        boolean collision = false, hazard = false, noPhysics = false;
        for (ServerPlayer player : List.of(carrier, passenger)) {
            collision |= player.serverLevel().getBlockCollisions(player, player.getBoundingBox().deflate(0.002)).iterator().hasNext();
            hazard |= player.isInWall() || player.isInLava() || player.isOnFire();
            noPhysics |= player.noPhysics;
        }
        if (collision) sizeCollisionTicks++;
        if (hazard) sizeHazardTicks++;
        if (noPhysics) sizeNoPhysicsTicks++;
        if ((collision || hazard || noPhysics) && sizeFirstUnsafe == null) {
            sizeFirstUnsafe = new JsonObject();
            sizeFirstUnsafe.addProperty("tick", event.getServer().getTickCount());
            sizeFirstUnsafe.addProperty("blockCollision", collision);
            sizeFirstUnsafe.addProperty("hazard", hazard);
            sizeFirstUnsafe.addProperty("noPhysics", noPhysics);
            sizeFirstUnsafe.add("carrier", entityState(carrier, CarryManager.get(event.getServer())));
            sizeFirstUnsafe.add("passenger", entityState(passenger, CarryManager.get(event.getServer())));
        }
    }

    /** Normal-size native observations, independent of the completed scale suite. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void observeNativeBranch(ServerTickEvent.Post event) {
        if (!stage.equals("real-client-branch") && !stage.equals("real-client-handoff")) return;
        MinecraftServer server = event.getServer();
        List<LivingEntity> members = new ArrayList<>();
        for (String name : List.of("CarryA", "CarryB")) {
            ServerPlayer player = server.getPlayerList().getPlayerByName(name);
            if (player != null) members.add(player);
        }
        for (UUID id : FIXTURES.values()) {
            Entity entity = find(server, id);
            if (entity instanceof LivingEntity living) members.add(living);
        }
        branchObservedTicks++;
        boolean collision = false, hazard = false, noPhysics = false;
        for (LivingEntity member : members) {
            branchMinimumHealth.merge(member.getStringUUID(), member.getHealth(), Math::min);
            collision |= member.level().getBlockCollisions(member, member.getBoundingBox().deflate(0.002)).iterator().hasNext();
            hazard |= member.isInWall() || member.isInLava() || member.isOnFire();
            noPhysics |= member.noPhysics;
        }
        if (collision) branchCollisionTicks++;
        if (hazard) branchHazardTicks++;
        if (noPhysics) branchNoPhysicsTicks++;
        if ((collision || hazard || noPhysics) && branchFirstUnsafe == null) {
            branchFirstUnsafe = new JsonObject();
            branchFirstUnsafe.addProperty("tick", server.getTickCount());
            JsonArray bodies = new JsonArray();
            for (LivingEntity member : members) bodies.add(entityState(member, CarryManager.get(server)));
            branchFirstUnsafe.add("bodies", bodies);
        }
    }

    /** Observation only; counts include the production protection probe's event. */
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void observeHandoffInteraction(PlayerInteractEvent.EntityInteract event) {
        if (stage.equals("real-client-handoff") && event.getEntity() instanceof ServerPlayer player
                && event.getHand() == InteractionHand.MAIN_HAND
                && event.getTarget().getUUID().equals(FIXTURES.get("handoff-pig"))) {
            HANDOFF_INTERACTIONS.merge(player.getScoreboardName(), 1, Integer::sum);
        }
    }

    /** Read-only receipt of native block interactions, including canceled ones. */
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void observeNativeBlockInteraction(PlayerInteractEvent.RightClickBlock event) {
        if (!stage.equals("real-client") || !(event.getEntity() instanceof ServerPlayer player)
                || event.getHand() != InteractionHand.MAIN_HAND || NATIVE_BLOCK_INTERACTIONS.size() >= 32) return;
        JsonObject observed = new JsonObject();
        observed.addProperty("player", player.getScoreboardName());
        observed.addProperty("tick", player.server.getTickCount());
        observed.addProperty("gameMode", player.gameMode.getGameModeForPlayer().getName());
        observed.addProperty("operator", player.server.getPlayerList().isOp(player.getGameProfile()));
        observed.addProperty("operatorCommands", player.hasPermissions(2));
        observed.addProperty("item", BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()).toString());
        observed.addProperty("canceled", event.isCanceled());
        observed.add("position", JSON.toJsonTree(List.of(event.getPos().getX(), event.getPos().getY(), event.getPos().getZ())));
        NATIVE_BLOCK_INTERACTIONS.add(observed);
    }

    @SubscribeEvent
    public static void serverPhaseStopped(ServerStoppedEvent event) {
        SERVER_PHASE_TIMINGS.remove(event.getServer());
    }

    private static JsonObject serverPhaseMetrics(MinecraftServer server) {
        ServerPhaseTiming timing = SERVER_PHASE_TIMINGS.get(server);
        long sum = 0, maximum = 0;
        int samples = 0;
        if (timing != null) for (long nanos : timing.nanos) if (nanos > 0) {
            sum += nanos;
            maximum = Math.max(maximum, nanos);
            samples++;
        }
        JsonObject result = new JsonObject();
        result.addProperty("scope", "ServerTickEvent.Pre HIGHEST through Post LOWEST; includes vanilla tick body and NORMAL Post handlers; excludes earlier Pre work, later same-priority Post handlers, and work outside these events");
        result.addProperty("includesNormalNeoForgeServerTickPost", true);
        result.addProperty("ringCapacity", 100);
        result.addProperty("sampleTicks", samples);
        result.addProperty("totalObservedTicks", timing == null ? 0 : timing.observedTicks);
        result.addProperty("lastCompletedServerTick", timing == null ? -1 : timing.lastCompletedTick);
        result.addProperty("meanTickMicros", samples == 0 ? 0 : sum / (1000.0 * samples));
        result.addProperty("maxTickMicros", maximum / 1000.0);
        return result;
    }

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
        if (requested.equals("spawner-configure") || requested.equals("opac-spawner-configure")) {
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
            ServerPlayer placingPlayer = actor(server, requested.equals("opac-spawner-configure") ? "CarryB" : "CarryA");
            placingPlayer.getInventory().setItem(0, glove());
            placingPlayer.inventoryMenu.broadcastChanges();
            return;
        }
        if (requested.equals("spawner-creative") || requested.equals("spawner-survival")) {
            actor(server, "CarryA").setGameMode(requested.endsWith("creative") ? GameType.CREATIVE : GameType.SURVIVAL);
            return;
        }
        if (requested.equals("mining")) {
            ServerPlayer rider = actor(server, "CarryB");
            Vec3 eyes = rider.getEyePosition();
            // Leave room for the player's hand passenger to rotate toward the
            // target. The previous x+1.25 fixture intersected that passenger.
            minePosition = BlockPos.containing(eyes.x + 2.75, eyes.y - 0.2, eyes.z);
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
        if (requested.equals("real-client-stress")) clearArena(level, -32, 32, -32, 32);
        else clearArena(level);
        manager.configure(new CarryManager.Rules(requested.equals("stress") || requested.equals("real-client-stress") ? 100 : 16, 100,
                true, true, true, 4, 8, List.of(),
                List.of("minecraft:ender_dragon", "minecraft:wither"), 0.08F));
        server.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        server.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        level.setDayTime(6000);
        level.setDefaultSpawnPos(new BlockPos(0, 65, 0), 0);
        boolean blockStage = requested.startsWith("block-") || requested.startsWith("opac-") || requested.equals("ftb-outside") || requested.equals("crouch-clearance");
        boolean sizeStage = requested.startsWith("real-client-size-");
        for (int i = 0; i < NAMES.length; i++) {
            if (requested.startsWith("real-client") && i >= 2) continue;
            ServerPlayer player = actor(server, NAMES[i]);
            player.setGameMode(GameType.SURVIVAL);
            player.setShiftKeyDown(false);
            if (!sizeStage) player.getAttribute(Attributes.SCALE).setBaseValue(
                    requested.equals("tree") && (i == 0 || i == 3) ? 0.5 : requested.equals("tree") && i == 1 ? 1.25 : 1.0);
            double x = i == 0 ? 0.5 : blockStage ? 6.5 + i * 2 : i == 3 ? -0.8 : 0.5 + i * 1.3;
            if (requested.equals("real-client-size-hand")) x += 8;
            if (requested.equals("chunk-boundary")) x += 14;
            player.teleportTo(level, x, 65, 0.5, Set.of(), 0, 0);
            player.setDeltaMovement(Vec3.ZERO);
            if (sizeStage) player.fallDistance = 0;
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
        if (requested.equals("opac-outside")) {
            actor(server, "CarryA").teleportTo(level, -3.5, 65, 3.5, Set.of(), 0, 0);
        }
        switch (requested) {
            case "tree", "logout", "death", "reset", "real-client", "chunk-boundary" -> { }
            case "real-client-handoff" -> {
                // Prepare one ordinary mob only. Players create every carry
                // relationship through their native glove interactions.
                Pig pig = EntityType.PIG.create(level);
                if (pig == null) throw new IllegalStateException("Could not prepare vanilla handoff pig");
                pig.moveTo(2.5, 65, 2.5, 0, 0);
                pig.setNoAi(true);
                pig.setPersistenceRequired();
                pig.addTag("carry-ci");
                pig.addTag("carry-ci-handoff");
                level.addFreshEntity(pig);
                FIXTURES.put("handoff-pig", pig.getUUID());
                branchObservedTicks = branchCollisionTicks = branchHazardTicks = branchNoPhysicsTicks = 0;
                branchMinimumHealth.clear();
                branchFirstUnsafe = null;
                HANDOFF_INTERACTIONS.clear();
            }
            case "real-client-branch" -> {
                // Two ordinary-size players and two vanilla mobs. Only native
                // glove interactions may attach them; no carry graph is seeded.
                level.setBlock(new BlockPos(2, 66, 2), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
                for (String name : List.of("branch-hand", "branch-nested")) {
                    Pig pig = EntityType.PIG.create(level);
                    if (pig == null) throw new IllegalStateException("Could not prepare vanilla branch pig");
                    boolean nested = name.equals("branch-nested");
                    pig.moveTo(2.5, nested ? 67 : 65, nested ? 2.5 : -1.5, 0, 0);
                    pig.setNoAi(true);
                    pig.setPersistenceRequired();
                    pig.addTag("carry-ci");
                    pig.addTag("carry-ci-branch");
                    level.addFreshEntity(pig);
                    FIXTURES.put(name, pig.getUUID());
                }
                for (int y = 65; y <= 72; y++) for (int z = -3; z <= 3; z++) {
                    if (z != 0 || y >= 70) level.setBlock(new BlockPos(5, y, z), Blocks.STONE_BRICKS.defaultBlockState(), 3);
                    if (z != 0 || y >= 68) level.setBlock(new BlockPos(13, y, z), Blocks.OAK_PLANKS.defaultBlockState(), 3);
                }
                branchObservedTicks = branchCollisionTicks = branchHazardTicks = branchNoPhysicsTicks = 0;
                branchMinimumHealth.clear();
                branchFirstUnsafe = null;
            }
            case "real-client-size-head", "real-client-size-hand" -> {
                prepareControlledSize(actor(server, "CarryA"), actor(server, "CarryB"));
                // One-block-wide openings, all on the same real floor. The
                // head seat has a three-high passage and a two-high negative;
                // hand carry uses the ordinary door and a 1.5-high negative.
                for (int y = 65; y <= 70; y++) for (int z = -3; z <= 3; z++) {
                    if (z != 0 || y >= 68) level.setBlock(new BlockPos(5, y, z), Blocks.STONE_BRICKS.defaultBlockState(), 3);
                    if (z != 0 || y >= 67) level.setBlock(new BlockPos(11, y, z), Blocks.OAK_PLANKS.defaultBlockState(), 3);
                }
                var door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.EAST)
                        .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER).setValue(DoorBlock.OPEN, false);
                level.setBlock(new BlockPos(11, 65, 0), door, 3);
                level.setBlock(new BlockPos(11, 66, 0), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 3);
                var lowRoof = Blocks.SMOOTH_STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
                for (int x = 17; x <= 20; x++) {
                    level.setBlock(new BlockPos(x, 66, 0), lowRoof, 3);
                    for (int y = 65; y <= 69; y++) for (int z = -2; z <= 2; z++) {
                        if (z != 0) level.setBlock(new BlockPos(x, y, z), Blocks.POLISHED_ANDESITE.defaultBlockState(), 3);
                    }
                }
                sizeObservedTicks = sizeSeatedTicks = sizeCollisionTicks = sizeHazardTicks = sizeNoPhysicsTicks = 0;
                sizeCarrierMinimumHealth = actor(server, "CarryA").getHealth();
                sizePassengerMinimumHealth = actor(server, "CarryB").getHealth();
                sizeFirstUnsafe = null;
            }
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
            case "crouch-clearance" -> {
                // Floor at 64, feet at 65, top slab starts at 66.5: exactly
                // 1.5 blocks of headroom. Start outside so ordinary sneak input
                // chooses the pose before the player enters the low ceiling.
                actor(server, "CarryA").teleportTo(level, -2.5, 65, 0.5, Set.of(), -90, 0);
                var ceiling = Blocks.SMOOTH_STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
                for (int x = 0; x <= 4; x++) for (int z = -1; z <= 1; z++) {
                    level.setBlock(new BlockPos(x, 66, z), ceiling, 3);
                }
                for (int z = -1; z <= 1; z++) level.setBlock(new BlockPos(3, 65, z), Blocks.STONE.defaultBlockState(), 3);
                CarryTestMod.FixturePig pig = spawnFixture(level, 1.5, 65, 0.5);
                FIXTURES.put("crouch-rider", pig.getUUID());
            }
            case "portal", "portal-blocked", "portal-late-veto" -> {
                ServerLevel nether = server.getLevel(Level.NETHER);
                if (nether == null) throw new IllegalStateException("Nether is absent");
                clearArena(nether);
                portal(level, 12);
                portal(nether, 2);
                denyTravel = requested.equals("portal-blocked");
                denySecondTravel = requested.equals("portal-late-veto");
            }
            case "block-chest", "block-denied", "block-place-denied", "block-break-denied", "ftb-outside", "opac-outside" -> {
                BlockPos chestPosition = requested.equals("ftb-outside") || requested.equals("opac-outside") ? FTB_OUTSIDE_SOURCE : SOURCE;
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
            case "opac-spawner" -> {
                ServerPlayer owner = actor(server, "CarryB");
                owner.setGameMode(GameType.CREATIVE);
                owner.getInventory().setItem(0, new ItemStack(Items.SPAWNER, 1));
                owner.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                owner.inventoryMenu.broadcastChanges();
                actor(server, "CarryA").setGameMode(GameType.CREATIVE);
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
            case "real-client-stress" -> {
                // Visible vanilla entities; this only prepares the source mobs.
                // The real client assembles every edge through normal commands
                // or glove interaction. No graph edge is injected here.
                var scoreboard = server.getScoreboard();
                PlayerTeam team = scoreboard.getPlayerTeam("carry_ci_stress");
                if (team == null) team = scoreboard.addPlayerTeam("carry_ci_stress");
                team.setCollisionRule(Team.CollisionRule.NEVER);
                float[] groupYaw = {180, 90, -90, 0};
                for (int group = 0; group < groupYaw.length; group++) {
                    List<UUID> ids = new ArrayList<>();
                    for (int i = 0; i < 25; i++) {
                        Pig pig = EntityType.PIG.create(level);
                        if (pig == null) throw new IllegalStateException("Could not create visible vanilla stress pig");
                        pig.moveTo(1.8, 65, 0.5, groupYaw[group], 0);
                        pig.setYBodyRot(groupYaw[group]);
                        pig.setYHeadRot(groupYaw[group]);
                        pig.setNoAi(true);
                        pig.setPersistenceRequired();
                        pig.addTag("carry-ci");
                        scoreboard.addPlayerToTeam(pig.getStringUUID(), team);
                        if (!level.addFreshEntity(pig)) throw new IllegalStateException("Visible stress entity addition rejected");
                        ids.add(pig.getUUID());
                        STRESS.add(pig.getUUID());
                        if (i == 0) FIXTURES.put("stress-root-" + group, pig.getUUID());
                    }
                    STRESS_GROUPS.add(List.copyOf(ids));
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
        STRESS_GROUPS.clear();
        PlayerTeam stressTeam = server.getScoreboard().getPlayerTeam("carry_ci_stress");
        if (stressTeam != null) server.getScoreboard().removePlayerTeam(stressTeam);
        DENY_PICKUP.clear();
        DENY_BREAK.clear();
        DENY_PLACE.clear();
        denyTravel = false;
        denySecondTravel = false;
        memberNetherTravelAttempts = 0;
        expectedChest = null;
        expectedSpawner = null;
        NATIVE_BLOCK_INTERACTIONS.clear();
        minePosition = null;
        travelDenials = entityDenials = pickupDenials = breakDenials = placeDenials = 0;
    }

    private static void clearArena(ServerLevel level) {
        clearArena(level, -16, 31, -8, 8);
    }

    /** This is an owned fixture using base attributes, never an Origins/Fae provider. */
    private static void prepareControlledSize(ServerPlayer carrier, ServerPlayer passenger) {
        carrier.getAttribute(Attributes.SCALE).setBaseValue(0.67);
        passenger.getAttribute(Attributes.SCALE).setBaseValue(1.0);
    }

    private static void clearArena(ServerLevel level, int minX, int maxX, int minZ, int maxZ) {
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
            level.setBlock(new BlockPos(x, 64, z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
            for (int y = 65; y <= 73; y++) level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 2);
        }
    }

    private static void portal(ServerLevel level, int x) {
        // Finish the entire frame before any portal cells can validate neighbors.
        // Interleaved frame/interior construction can collapse an incomplete portal.
        for (int y = 64; y <= 72; y++) for (int z = -1; z <= 3; z++) {
            boolean frame = y == 64 || y == 72 || z == -1 || z == 3;
            if (frame) level.setBlock(new BlockPos(x, y, z), Blocks.OBSIDIAN.defaultBlockState(), 2);
        }
        for (int y = 65; y <= 71; y++) for (int z = 0; z <= 2; z++)
            level.setBlock(new BlockPos(x, y, z),
                    Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, Direction.Axis.Z), 18);
        if (!level.getBlockState(new BlockPos(x, 65, 0)).is(Blocks.NETHER_PORTAL))
            throw new IllegalStateException("The gameplay portal fixture did not retain a portal block");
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
        result.addProperty("pose", entity.getPose().name());
        result.addProperty("shift", entity.isShiftKeyDown());
        result.addProperty("height", entity.getBbHeight());
        result.addProperty("width", entity.getBbWidth());
        var box = entity.getBoundingBox();
        result.add("boundingBox", JSON.toJsonTree(Map.of("minX", box.minX, "minY", box.minY, "minZ", box.minZ,
                "maxX", box.maxX, "maxY", box.maxY, "maxZ", box.maxZ)));
        result.addProperty("blockCollision", entity.level().getBlockCollisions(entity, box.deflate(0.002)).iterator().hasNext());
        result.addProperty("onGround", entity.onGround());
        result.addProperty("fallDistance", entity.fallDistance);
        result.addProperty("noPhysics", entity.noPhysics);
        result.addProperty("inWall", entity.isInWall());
        result.addProperty("inLava", entity.isInLava());
        result.addProperty("onFire", entity.isOnFire());
        Vec3 vehicleAttachment = entity.getAttachments().get(EntityAttachment.VEHICLE, 0, entity.getYRot());
        result.add("vehicleAttachment", JSON.toJsonTree(Map.of("x", vehicleAttachment.x, "y", vehicleAttachment.y, "z", vehicleAttachment.z)));
        result.addProperty("alive", entity.isAlive());
        result.addProperty("removed", entity.isRemoved());
        result.addProperty("passenger", entity.isPassenger());
        Entity vehicle = entity.getVehicle();
        result.addProperty("vehicle", vehicle == null ? null : vehicle.getStringUUID());
        result.addProperty("vehicleType", vehicle == null ? null : BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()).toString());
        result.addProperty("shouldRiderSit", vehicle != null && vehicle.shouldRiderSit());
        result.addProperty("portalProcess", entity.portalProcess != null);
        result.addProperty("portalCooldown", entity.isOnPortalCooldown());
        result.addProperty("feetBlock", BuiltInRegistries.BLOCK.getKey(entity.level().getBlockState(entity.blockPosition()).getBlock()).toString());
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
        result.add("runtimeProof", RuntimeProof.snapshot());
        result.addProperty("stage", stage);
        result.addProperty("serverSessionId", SERVER_SESSION_ID.toString());
        result.addProperty("tick", server.getTickCount());
        result.addProperty("edgeCount", manager.totalEdges());
        JsonObject actors = new JsonObject();
        for (String name : NAMES) {
            ServerPlayer player = server.getPlayerList().getPlayerByName(name);
            if (player == null) continue;
            JsonObject item = entityState(player, manager);
            item.addProperty("realPlayer", !(player instanceof FakePlayer));
            item.addProperty("gameMode", player.gameMode.getGameModeForPlayer().getName());
            item.addProperty("operator", server.getPlayerList().isOp(player.getGameProfile()));
            item.addProperty("operatorCommands", player.hasPermissions(2));
            item.addProperty("scale", player.getAttributeValue(Attributes.SCALE));
            item.addProperty("scaleBase", player.getAttribute(Attributes.SCALE).getBaseValue());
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
        if (stage.startsWith("real-client-size-")) {
            JsonObject size = new JsonObject();
            size.addProperty("actualFaeTested", false);
            size.addProperty("controlledSizeOnly", true);
            size.addProperty("faeProfileStatus", "missing-effective-profile-and-unconfirmed-provider-hosting");
            size.addProperty("mechanism", "Vanilla minecraft:generic.scale base attribute, no provider mod or data");
            size.add("loadedModIds", JSON.toJsonTree(ModList.get().getMods().stream()
                    .map(info -> info.getModId()).sorted().toList()));
            size.addProperty("carrierBaseScale", 0.67);
            size.addProperty("passengerBaseScale", 1.0);
            size.addProperty("observedTicks", sizeObservedTicks);
            size.addProperty("seatedTicks", sizeSeatedTicks);
            size.addProperty("blockCollisionTicks", sizeCollisionTicks);
            size.addProperty("hazardTicks", sizeHazardTicks);
            size.addProperty("noPhysicsTicks", sizeNoPhysicsTicks);
            size.addProperty("carrierMinimumHealth", sizeCarrierMinimumHealth);
            size.addProperty("passengerMinimumHealth", sizePassengerMinimumHealth);
            if (sizeFirstUnsafe != null) size.add("firstUnsafe", sizeFirstUnsafe.deepCopy());
            size.add("tallOpening", JSON.toJsonTree(Map.of("x", 5, "floorY", 65, "width", 1, "height", 3)));
            size.add("ordinaryOpening", JSON.toJsonTree(Map.of("x", 11, "floorY", 65, "width", 1, "height", 2)));
            size.add("lowOpening", JSON.toJsonTree(Map.of("x", 17, "floorY", 65, "width", 1, "height", 1.5)));
            size.add("ordinaryDoor", blockState(server.overworld(), new BlockPos(11, 65, 0)));
            result.add("controlledSize", size);
        }
        JsonObject fixtures = new JsonObject();
        for (var entry : FIXTURES.entrySet()) {
            Entity entity = find(server, entry.getValue());
            if (entity != null) fixtures.add(entry.getKey(), entityState(entity, manager));
        }
        result.add("fixtures", fixtures);
        if (stage.equals("real-client-branch") || stage.equals("real-client-handoff")) {
            JsonObject branch = new JsonObject();
            branch.addProperty("actualFaeTested", false);
            branch.addProperty("controlledSizeOnly", false);
            branch.addProperty("scaleMechanism", "Unmodified vanilla player base and effective scale 1.0");
            branch.addProperty("observedTicks", branchObservedTicks);
            branch.addProperty("blockCollisionTicks", branchCollisionTicks);
            branch.addProperty("hazardTicks", branchHazardTicks);
            branch.addProperty("noPhysicsTicks", branchNoPhysicsTicks);
            branch.addProperty("collisionTolerance", 0.002);
            branch.add("minimumHealth", JSON.toJsonTree(branchMinimumHealth));
            branch.add("logins", JSON.toJsonTree(LOGINS));
            branch.add("logouts", JSON.toJsonTree(LOGOUTS));
            branch.add("loadedModIds", JSON.toJsonTree(ModList.get().getMods().stream().map(info -> info.getModId()).sorted().toList()));
            if (branchFirstUnsafe != null) branch.add("firstUnsafe", branchFirstUnsafe.deepCopy());
            List<String> pigs = new ArrayList<>();
            for (ServerLevel world : server.getAllLevels()) for (Entity entity : world.getAllEntities()) {
                String tag = stage.equals("real-client-handoff") ? "carry-ci-handoff" : "carry-ci-branch";
                if (entity.getType() == EntityType.PIG && entity.getTags().contains(tag) && entity.isAlive())
                    pigs.add(entity.getStringUUID());
            }
            pigs.sort(String::compareTo);
            branch.add("independentWorldPigUuids", JSON.toJsonTree(pigs));
            if (stage.equals("real-client-handoff")) {
                branch.addProperty("normalSizeHandoffOnly", true);
                branch.add("interactionEvents", JSON.toJsonTree(HANDOFF_INTERACTIONS));
                branch.addProperty("interactionCountScope", "Observed entity-interaction events include production protection probes; they are not a click count");
                result.add("nativeHandoff", branch);
            } else result.add("nativeBranch", branch);
        }
        JsonArray stress = new JsonArray();
        int liveStress = 0;
        for (UUID id : STRESS) {
            stress.add(id.toString());
            Entity entity = find(server, id);
            if (entity != null && entity.isAlive()) liveStress++;
        }
        result.add("stressEntities", stress);
        result.addProperty("liveStressEntities", liveStress);
        if (stage.equals("real-client-stress")) {
            // Independently enumerate actual loaded pigs, not just the seeded
            // UUID list or carry graph. Observation only, including after drop.
            JsonArray bodies = new JsonArray();
            for (ServerLevel world : server.getAllLevels()) for (Entity entity : world.getAllEntities()) {
                if (entity.getType() == EntityType.PIG && !entity.isRemoved()) bodies.add(entityState(entity, manager));
            }
            result.add("stressEntityStates", bodies);
            result.add("carryLimits", JSON.toJsonTree(Map.of("maxCarried", manager.rules().maxCarried(),
                    "maxDepth", manager.rules().maxDepth())));
        }
        ServerPlayer rootPlayer = server.getPlayerList().getPlayerByName("CarryA");
        if (rootPlayer != null) result.add("tree", JSON.toJsonTree(manager.snapshot(rootPlayer)));
        if (!STRESS_GROUPS.isEmpty()) {
            result.add("stressGroups", JSON.toJsonTree(STRESS_GROUPS));
            if (rootPlayer != null) result.addProperty("stressRoot", rootPlayer.getStringUUID());
            result.add("stressTopology", JSON.toJsonTree(Map.of(
                    "layout", "four-combs", "rootBranches", 4, "entitiesPerBranch", 25,
                    "spinePerBranch", 13, "headLeavesPerBranch", 12,
                    "nestedBranchPoints", 48, "expectedEdges", 100, "expectedNodes", 101)));
        }
        result.add("metrics", JSON.toJsonTree(manager.metrics()));
        // Legacy report key retained for comparability. This is the vanilla
        // timing ring used by /neoforge tps, recorded BEFORE ServerTickEvent.Post.
        // Carry Everything's Post handlers are therefore outside this sample.
        long[] serverTimes = server.getTickTimesNanos();
        long totalServerNanos = 0, maxServerNanos = 0;
        int measuredServerTicks = 0;
        for (long nanos : serverTimes) if (nanos > 0) {
            totalServerNanos += nanos;
            maxServerNanos = Math.max(maxServerNanos, nanos);
            measuredServerTicks++;
        }
        JsonObject serverMetrics = new JsonObject();
        serverMetrics.addProperty("scope", "Vanilla tickServer ring before NeoForge ServerTickEvent.Post; excludes Carry Everything post-tick services");
        serverMetrics.addProperty("includesNeoForgeServerTickPost", false);
        serverMetrics.addProperty("sampleTicks", measuredServerTicks);
        serverMetrics.addProperty("meanTickMicros", measuredServerTicks == 0 ? 0 : totalServerNanos / 1000.0 / measuredServerTicks);
        serverMetrics.addProperty("maxTickMicros", maxServerNanos / 1000.0);
        result.add("serverMetrics", serverMetrics);
        result.add("serverPhaseMetrics", serverPhaseMetrics(server));
        result.add("source", blockState(server.overworld(), SOURCE));
        result.add("destination", blockState(server.overworld(), DESTINATION));
        result.add("door", blockState(server.overworld(), DOOR));
        result.add("outsideSource", blockState(server.overworld(), FTB_OUTSIDE_SOURCE));
        result.add("claimedDestination", blockState(server.overworld(), FTB_CLAIMED_DESTINATION));
        if (expectedChest != null) result.addProperty("expectedChest", expectedChest);
        if (expectedSpawner != null) result.addProperty("expectedSpawner", expectedSpawner);
        if (stage.equals("real-client")) {
            JsonObject nativeBlocks = new JsonObject();
            nativeBlocks.add("interactions", JSON.toJsonTree(NATIVE_BLOCK_INTERACTIONS));
            nativeBlocks.addProperty("interactionCountScope", "Server event receipts can include production protection probes; not a click count");
            UUID sourceOwner = PlacementLedger.owner(server.overworld(), SOURCE);
            UUID destinationOwner = PlacementLedger.owner(server.overworld(), DESTINATION);
            nativeBlocks.addProperty("sourceOwner", sourceOwner == null ? null : sourceOwner.toString());
            nativeBlocks.addProperty("destinationOwner", destinationOwner == null ? null : destinationOwner.toString());
            List<List<Integer>> spawners = new ArrayList<>();
            for (int x = 0; x <= 6; x++) for (int y = 64; y <= 68; y++) for (int z = 0; z <= 1; z++) {
                if (server.overworld().getBlockState(new BlockPos(x, y, z)).is(Blocks.SPAWNER))
                    spawners.add(List.of(x, y, z));
            }
            nativeBlocks.add("worldSpawnerPositions", JSON.toJsonTree(spawners));
            nativeBlocks.addProperty("worldCountScope", "Prepared source/destination region x=0..6, y=64..68, z=0..1");
            int droppedSpawners = 0;
            for (Entity entity : server.overworld().getAllEntities()) {
                if (entity instanceof ItemEntity item && item.getItem().is(Items.SPAWNER)) droppedSpawners += item.getItem().getCount();
            }
            nativeBlocks.addProperty("droppedSpawnerItems", droppedSpawners);
            result.add("nativeBlocks", nativeBlocks);
        }
        if (minePosition != null) {
            JsonObject mine = blockState(server.overworld(), minePosition);
            ServerPlayer miner = server.getPlayerList().getPlayerByName("CarryB");
            if (miner != null && miner.level() == server.overworld()) {
                var miningState = server.overworld().getBlockState(minePosition);
                float progress = miningState.isAir() ? 0 : miningState.getDestroyProgress(miner, server.overworld(), minePosition);
                mine.addProperty("destroyProgress", Float.isFinite(progress) ? progress : 0);
            }
            result.add("mine", mine);
            result.add("minePosition", JSON.toJsonTree(Map.of("x", minePosition.getX(), "y", minePosition.getY(), "z", minePosition.getZ())));
        }
        result.add("denials", JSON.toJsonTree(Map.of("travel", travelDenials, "entity", entityDenials,
                "pickup", pickupDenials, "break", breakDenials, "place", placeDenials)));
        result.addProperty("memberNetherTravelAttempts", memberNetherTravelAttempts);
        int seats = 0;
        int passengerOccurrences = 0;
        boolean allSeatPassengersAlive = true;
        Set<UUID> actualSeatRiders = new java.util.TreeSet<>();
        Set<UUID> actualSeatEntities = new java.util.TreeSet<>();
        for (ServerLevel level : server.getAllLevels()) for (Entity entity : level.getAllEntities()) {
            ResourceLocation type = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            if (type.getNamespace().equals("carryeverything") && type.getPath().equals("seat") && !entity.isRemoved()) {
                seats++;
                actualSeatEntities.add(entity.getUUID());
                for (Entity passenger : entity.getPassengers()) {
                    passengerOccurrences++;
                    actualSeatRiders.add(passenger.getUUID());
                    allSeatPassengersAlive &= passenger.isAlive() && !passenger.isRemoved() && passenger.getVehicle() == entity;
                }
            }
        }
        result.addProperty("liveSeatEntities", seats);
        result.addProperty("actualSeatedRiders", actualSeatRiders.size());
        result.addProperty("seatPassengerOccurrences", passengerOccurrences);
        result.addProperty("duplicateSeatPassengerOccurrences", passengerOccurrences - actualSeatRiders.size());
        result.addProperty("allSeatPassengersAlive", allSeatPassengersAlive);
        result.add("actualSeatRiderUuids", JSON.toJsonTree(actualSeatRiders));
        result.add("actualSeatEntityUuids", JSON.toJsonTree(actualSeatEntities));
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
                policy.addProperty("sourceHasAuthorizedClaim", ClaimProtection.hasAuthorizedClaim(player, server.overworld(), SOURCE, BlockCarryService.rules().claimModIds()));
                policy.addProperty("outsideHasAuthorizedClaim", ClaimProtection.hasAuthorizedClaim(player, server.overworld(), FTB_OUTSIDE_SOURCE, BlockCarryService.rules().claimModIds()));
                policy.addProperty("destinationHasAuthorizedClaim", ClaimProtection.hasAuthorizedClaim(player, server.overworld(), FTB_CLAIMED_DESTINATION, BlockCarryService.rules().claimModIds()));
                permissions.add(name, policy);
            }
            ftb.add("players", permissions);
            result.add("ftb", ftb);
        }
        if (ModList.get().isLoaded("openpartiesandclaims")) {
            JsonObject opac = new JsonObject();
            ModList.get().getModContainerById("openpartiesandclaims").ifPresent(container ->
                    opac.addProperty("version", container.getModInfo().getVersion().toString()));
            JsonObject permissions = new JsonObject();
            for (String name : NAMES) {
                ServerPlayer player = server.getPlayerList().getPlayerByName(name);
                if (player == null) continue;
                JsonObject policy = new JsonObject();
                policy.add("source", JSON.toJsonTree(OpacAdapter.inspectClaim(player, server.overworld(), SOURCE)));
                policy.add("outsideSource", JSON.toJsonTree(OpacAdapter.inspectClaim(player, server.overworld(), FTB_OUTSIDE_SOURCE)));
                policy.add("claimedDestination", JSON.toJsonTree(OpacAdapter.inspectClaim(player, server.overworld(), FTB_CLAIMED_DESTINATION)));
                policy.add("portalSource", JSON.toJsonTree(OpacAdapter.inspectClaim(player, server.overworld(), new BlockPos(12, 65, 0))));
                ServerLevel nether = server.getLevel(Level.NETHER);
                if (nether != null) {
                    policy.addProperty("netherLandingLoaded", nether.hasChunkAt(new BlockPos(2, 65, 0)));
                    policy.add("netherLanding", JSON.toJsonTree(OpacAdapter.inspectClaim(player, nether, new BlockPos(2, 65, 0))));
                }
                policy.addProperty("sourceHasAuthorizedClaim", ClaimProtection.hasAuthorizedClaim(player, server.overworld(), SOURCE, BlockCarryService.rules().claimModIds()));
                policy.addProperty("outsideHasAuthorizedClaim", ClaimProtection.hasAuthorizedClaim(player, server.overworld(), FTB_OUTSIDE_SOURCE, BlockCarryService.rules().claimModIds()));
                policy.addProperty("destinationHasAuthorizedClaim", ClaimProtection.hasAuthorizedClaim(player, server.overworld(), FTB_CLAIMED_DESTINATION, BlockCarryService.rules().claimModIds()));
                permissions.add(name, policy);
            }
            opac.add("players", permissions);
            result.add("opac", opac);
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
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !player.getGameProfile().getName().equals("CarryC") || event.getDimension() != Level.NETHER) return;
        memberNetherTravelAttempts++;
        if (denyTravel || (denySecondTravel && memberNetherTravelAttempts == 2)) {
            event.setCanceled(true);
            travelDenials++;
        }
    }
}
