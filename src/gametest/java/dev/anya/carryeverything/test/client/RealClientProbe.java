package dev.anya.carryeverything.test.client;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.anya.carryeverything.house.HouseBodyEntity;
import dev.anya.carryeverything.test.RuntimeProof;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;

/**
 * Actions-only control of actual, rendering NeoForge clients in an isolated local
 * fixture world. This test source set is never included in the deliverable JAR.
 * The launcher uses Minecraft's native --quickPlayMultiplayer login. Gameplay
 * actions below use ordinary key mappings, client game mode methods and commands;
 * this class cannot call the server carry manager or change authoritative state.
 */
@EventBusSubscriber(modid = "carryeverything_test", value = Dist.CLIENT)
public final class RealClientProbe {
    private static final Gson JSON = new Gson();
    private static final boolean ENABLED = Boolean.getBoolean("carryeverything.clientProbe")
            && Boolean.getBoolean("carryeverything.ci")
            && "true".equals(System.getenv("GITHUB_ACTIONS"));
    private static Path control;
    private static long ticks, frames, worldFrames, completed;
    private static String lastId = "", fatal;
    private static JsonObject active;
    private static int remaining;
    private static BlockPos mining;
    private static Direction miningFace;
    private static boolean screenshotPending;
    private static boolean aimedActionPending;
    private static final Set<UUID> pigsThisFrame = new HashSet<>();
    private static final Set<UUID> observedPigs = new HashSet<>();
    private static List<UUID> pigsLastFrame = List.of();
    private static final List<JsonObject> systemMessages = new ArrayList<>();
    private static long systemMessageSequence;

    private RealClientProbe() {}

    /** Read-only receipt of native system feedback; no message is injected or changed. */
    @SubscribeEvent
    public static void systemMessage(ClientChatReceivedEvent.System event) {
        if (!ENABLED) return;
        JsonObject observed = new JsonObject();
        observed.addProperty("sequence", ++systemMessageSequence);
        observed.addProperty("clientTick", ticks);
        observed.addProperty("overlay", event.isOverlay());
        observed.addProperty("text", event.getMessage().getString());
        systemMessages.add(observed);
        if (systemMessages.size() > 32) systemMessages.remove(0);
    }

    @SubscribeEvent
    public static void beforeTick(ClientTickEvent.Pre event) {
        if (!ENABLED || active == null || fatal != null) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return;
        if (operation().equals("walk")) {
            minecraft.options.keyUp.setDown(flag(active, "forward"));
            minecraft.options.keyDown.setDown(flag(active, "back"));
            minecraft.options.keyLeft.setDown(flag(active, "left"));
            minecraft.options.keyRight.setDown(flag(active, "right"));
            minecraft.options.keyJump.setDown(flag(active, "jump"));
            minecraft.options.keyShift.setDown(flag(active, "sneak"));
            minecraft.options.keySprint.setDown(flag(active, "sprint"));
        } else if (operation().equals("use_item")) minecraft.options.keyUse.setDown(true);
    }

    @SubscribeEvent
    public static void afterFrame(RenderFrameEvent.Post event) {
        if (!ENABLED) return;
        frames++;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && minecraft.level != null && minecraft.screen == null) worldFrames++;
        pigsLastFrame = pigsThisFrame.stream().sorted().toList();
        pigsThisFrame.clear();
    }

    /** Rendering observations only; a submitted pig may still be partly occluded. */
    @SubscribeEvent
    public static void afterLivingRender(RenderLivingEvent.Post<?, ?> event) {
        if (ENABLED && event.getEntity().getType() == EntityType.PIG
                && (observedPigs.isEmpty() || observedPigs.contains(event.getEntity().getUUID()))) {
            pigsThisFrame.add(event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void afterTick(ClientTickEvent.Post event) {
        if (!ENABLED) return;
        ticks++;
        Minecraft minecraft = Minecraft.getInstance();
        try {
            initialize(minecraft);
            if (fatal != null) {
                if (ticks % 20 == 0) writeState(minecraft);
                return;
            }
            if (active != null) advance(minecraft);
            else readCommand(minecraft);
            if (ticks % 5 == 0) writeState(minecraft);
        } catch (Exception error) {
            releaseKeys(minecraft);
            if (active != null) {
                try { finish(minecraft, error.toString()); }
                catch (IOException writeError) { error.addSuppressed(writeError); }
            }
            fatal = error.toString();
            System.err.println("CARRY_CLIENT_FAILURE " + fatal);
            error.printStackTrace();
            try { if (control != null) writeState(minecraft); }
            catch (IOException writeError) { writeError.printStackTrace(); }
        }
    }

    private static void initialize(Minecraft minecraft) throws IOException {
        if (control != null) return;
        String configured = System.getProperty("carryeverything.clientProbeControlDir", "");
        String workspace = System.getenv("GITHUB_WORKSPACE");
        if (configured.isBlank() || workspace == null) throw new IllegalStateException("Missing Actions probe paths");
        Path allowed = Path.of(workspace).toAbsolutePath().normalize().resolve("build/client-evidence/control");
        Path requested = Path.of(configured).toAbsolutePath().normalize();
        if (!requested.startsWith(allowed) || requested.equals(allowed)) {
            throw new IllegalStateException("Client controls must stay in the isolated build evidence directory");
        }
        Files.createDirectories(requested);
        control = requested;
        JsonObject proof = RuntimeProof.snapshot();
        // Use the actual client game directory, independently of the shell cwd.
        // Preserve the observation even when validation deliberately stops CI.
        writeJson(minecraft.gameDirectory.toPath().resolve("runtime-proof.json"), proof);
        if (!proof.get("valid").getAsBoolean()) {
            throw new IllegalStateException("Packaged client runtime verification failed: " + proof.get("errors"));
        }
    }

    private static void readCommand(Minecraft minecraft) throws IOException {
        Path command = control.resolve("command.json");
        if (!Files.isRegularFile(command)) return;
        JsonObject next = JsonParser.parseString(Files.readString(command, StandardCharsets.UTF_8)).getAsJsonObject();
        String id = next.get("id").getAsString();
        if (!id.matches("[0-9]{5}")) throw new IllegalArgumentException("Invalid command id");
        if (id.equals(lastId)) return;
        lastId = id;
        active = next;
        remaining = integer(next, "ticks", 3);
        if (remaining < 1 || remaining > 600) throw new IllegalArgumentException("Command duration is outside 1..600 ticks");
        trace("command", next);
        String operation = operation();
        if (operation.equals("snapshot")) { finish(minecraft, null); return; }
        if (operation.equals("quit")) {
            finish(minecraft, null);
            minecraft.stop();
            return;
        }
        if (operation.equals("reconnect")) {
            if (minecraft.player != null || minecraft.level != null || minecraft.getConnection() != null)
                throw new IllegalStateException("Reconnect requires the previous native connection to be closed");
            // Same ordinary multiplayer connection screen as the native Join
            // action. The fixture can reconnect only to its localhost server.
            minecraft.disconnect(new TitleScreen());
            ConnectScreen.startConnecting(new TitleScreen(), minecraft,
                    ServerAddress.parseString("127.0.0.1:25565"),
                    new ServerData("Carry Everything isolated fixture", "127.0.0.1:25565", ServerData.Type.OTHER), false, null);
            finish(minecraft, null);
            return;
        }
        if (minecraft.player == null || minecraft.level == null || minecraft.gameMode == null
                || minecraft.getConnection() == null) throw new IllegalStateException("Client is not in a world");
        switch (operation) {
            case "wait" -> { }
            case "observe_entities" -> {
                JsonArray ids = next.getAsJsonArray("uuids");
                if (ids.size() > 101) throw new IllegalArgumentException("Observation filter exceeds fixture size");
                observedPigs.clear();
                ids.forEach(pigId -> observedPigs.add(UUID.fromString(pigId.getAsString())));
            }
            case "command" -> {
                String text = next.get("text").getAsString();
                if (text.startsWith("/") || text.length() > 256) throw new IllegalArgumentException("Use a plain bounded command without slash");
                minecraft.getConnection().sendCommand(text);
            }
            case "look" -> {
                minecraft.player.setYRot(number(next, "yaw", minecraft.player.getYRot()));
                minecraft.player.setXRot(Math.max(-90, Math.min(90, number(next, "pitch", minecraft.player.getXRot()))));
            }
            case "walk" -> {
                if (minecraft.screen != null) throw new IllegalStateException("A screen is blocking ordinary movement: " + minecraft.screen.getClass().getName());
                minecraft.player.setYRot(number(next, "yaw", minecraft.player.getYRot()));
                minecraft.player.setXRot(number(next, "pitch", minecraft.player.getXRot()));
            }
            case "select" -> {
                int slot = integer(next, "slot", 0);
                if (slot < 0 || slot > 8) throw new IllegalArgumentException("Hotbar slot outside 0..8");
                minecraft.player.getInventory().selected = slot;
            }
            case "interact" -> {
                Entity target = target(minecraft, next.get("target").getAsString());
                aim(minecraft, target.getBoundingBox().getCenter());
                aimedActionPending = true;
            }
            case "use_block" -> {
                BlockPos position = position(next);
                Direction face = face(next);
                Vec3 hit = Vec3.atCenterOf(position).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
                aim(minecraft, hit);
                aimedActionPending = true;
            }
            case "mine_block" -> {
                mining = position(next);
                miningFace = face(next);
                aim(minecraft, Vec3.atCenterOf(mining));
                aimedActionPending = true;
            }
            case "use_item" -> {
                minecraft.options.keyUse.setDown(true);
                var result = minecraft.gameMode.useItem(minecraft.player, hand(next));
                active.addProperty("localResult", result.toString());
            }
            case "inventory_open" -> minecraft.setScreen(new InventoryScreen(minecraft.player));
            case "inventory_click" -> minecraft.gameMode.handleInventoryMouseClick(
                    minecraft.player.containerMenu.containerId, integer(next, "slot", 0), integer(next, "button", 0),
                    ClickType.valueOf(next.has("clickType") ? next.get("clickType").getAsString() : "PICKUP"), minecraft.player);
            case "inventory_close" -> minecraft.player.closeContainer();
            case "camera" -> minecraft.options.setCameraType(CameraType.valueOf(next.get("mode").getAsString()));
            case "screenshot" -> {
                String filename = next.get("file").getAsString();
                if (!filename.matches("[A-Za-z0-9_-]{1,64}\\.png")) throw new IllegalArgumentException("Invalid screenshot filename");
                active.add("clientAtCapture", state(minecraft));
                active.add("submittedPigRenderUuidsAtCapture", JSON.toJsonTree(pigsLastFrame));
                screenshotPending = true;
                Screenshot.grab(minecraft.gameDirectory, filename, minecraft.getMainRenderTarget(), result -> minecraft.execute(() -> {
                    try {
                        if (active != null && operation().equals("screenshot")) {
                            active.addProperty("screenshotMessage", result.getString());
                            active.addProperty("screenshot", minecraft.gameDirectory.toPath().resolve("screenshots").resolve(filename).toString());
                            screenshotPending = false;
                            finish(minecraft, null);
                        }
                    } catch (IOException error) { fatal = error.toString(); }
                }));
            }
            case "disconnect" -> {
                minecraft.getConnection().getConnection().disconnect(Component.literal("Carry Everything CI requested disconnect"));
            }
            default -> throw new IllegalArgumentException("Unknown probe action " + operation);
        }
    }

    private static void advance(Minecraft minecraft) throws IOException {
        if (screenshotPending) {
            if (--remaining <= -200) throw new IllegalStateException("Screenshot write timed out");
            return;
        }
        if (aimedActionPending) {
            // The previous Post tick changed only normal local look state. A full
            // client tick has now sent its ordinary look update before this action.
            if (minecraft.player == null || minecraft.gameMode == null || minecraft.level == null) {
                throw new IllegalStateException("Disconnected before the aimed gameplay action");
            }
            switch (operation()) {
                case "interact" -> {
                    Entity target = target(minecraft, active.get("target").getAsString());
                    var result = minecraft.gameMode.interact(minecraft.player, target, hand(active));
                    active.addProperty("localResult", result.toString());
                    minecraft.player.swing(hand(active));
                }
                case "use_block" -> {
                    BlockPos position = position(active);
                    Direction face = face(active);
                    Vec3 hit = Vec3.atCenterOf(position).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
                    var result = minecraft.gameMode.useItemOn(minecraft.player, hand(active), new BlockHitResult(hit, face, position, false));
                    active.addProperty("localResult", result.toString());
                    minecraft.player.swing(hand(active));
                }
                case "mine_block" -> active.addProperty("startResult", minecraft.gameMode.startDestroyBlock(mining, miningFace));
                default -> throw new IllegalStateException("Unexpected deferred gameplay action");
            }
            aimedActionPending = false;
            return;
        }
        if (mining != null) {
            if (minecraft.level == null || minecraft.gameMode == null) throw new IllegalStateException("Disconnected while mining");
            if (minecraft.level.getBlockState(mining).isAir()) {
                active.addProperty("clientObservedAir", true);
                finish(minecraft, null);
                return;
            }
            minecraft.gameMode.continueDestroyBlock(mining, miningFace);
            minecraft.player.swing(InteractionHand.MAIN_HAND);
        }
        if (--remaining <= 0) finish(minecraft, null);
    }

    private static void finish(Minecraft minecraft, String failure) throws IOException {
        if (active == null) return;
        JsonObject result = new JsonObject();
        result.addProperty("id", lastId);
        result.addProperty("ok", failure == null);
        if (failure != null) result.addProperty("error", failure);
        result.add("command", active.deepCopy());
        releaseKeys(minecraft);
        if (mining != null && minecraft.gameMode != null) minecraft.gameMode.stopDestroyBlock();
        if (operation().equals("use_item") && minecraft.gameMode != null && minecraft.player != null) {
            minecraft.gameMode.releaseUsingItem(minecraft.player);
        }
        result.add("state", state(minecraft));
        writeJson(control.resolve(lastId + ".result.json"), result);
        trace("result", result);
        completed++;
        active = null;
        mining = null;
        miningFace = null;
        screenshotPending = false;
        aimedActionPending = false;
    }

    private static void releaseKeys(Minecraft minecraft) {
        minecraft.options.keyUp.setDown(false);
        minecraft.options.keyDown.setDown(false);
        minecraft.options.keyLeft.setDown(false);
        minecraft.options.keyRight.setDown(false);
        minecraft.options.keyJump.setDown(false);
        minecraft.options.keyShift.setDown(false);
        minecraft.options.keySprint.setDown(false);
        minecraft.options.keyUse.setDown(false);
        minecraft.options.keyAttack.setDown(false);
    }

    private static JsonObject state(Minecraft minecraft) {
        JsonObject result = new JsonObject();
        result.addProperty("ticks", ticks);
        result.addProperty("renderedFrames", frames);
        result.addProperty("renderedWorldFrames", worldFrames);
        result.add("submittedPigRenderUuidsLastFrame", JSON.toJsonTree(pigsLastFrame));
        result.add("observationFilterUuids", JSON.toJsonTree(observedPigs.stream().sorted().toList()));
        result.addProperty("completedCommands", completed);
        result.addProperty("systemMessageSequence", systemMessageSequence);
        result.add("receivedSystemMessages", JSON.toJsonTree(systemMessages));
        result.addProperty("wallMillis", System.currentTimeMillis());
        result.addProperty("username", minecraft.getUser().getName());
        result.addProperty("screen", minecraft.screen == null ? null : minecraft.screen.getClass().getName());
        result.addProperty("connected", minecraft.player != null && minecraft.level != null && minecraft.getConnection() != null);
        result.addProperty("hasNativePlayer", minecraft.player != null);
        result.addProperty("hasNativeWorld", minecraft.level != null);
        result.addProperty("hasNativeConnection", minecraft.getConnection() != null);
        result.addProperty("fatal", fatal);
        result.add("runtimeProof", RuntimeProof.snapshot());
        result.add("house", JSON.toJsonTree(dev.anya.carryeverything.house.client.HouseClient.observe()));
        JsonObject mods = new JsonObject();
        for (String id : new String[]{"minecraft", "neoforge", "carryeverything", "carryeverything_test", "carryon", "ftbchunks", "ftbteams", "ftblibrary", "architectury", "openpartiesandclaims"}) {
            ModList.get().getModContainerById(id).ifPresent(mod -> mods.addProperty(id, mod.getModInfo().getVersion().toString()));
        }
        result.add("mods", mods);
        result.add("loadedModIds", JSON.toJsonTree(ModList.get().getMods().stream()
                .map(info -> info.getModId()).sorted().toList()));
        if (minecraft.player != null) {
            addGeometry(result, minecraft.player);
            result.addProperty("uuid", minecraft.player.getStringUUID());
            result.addProperty("x", minecraft.player.getX()); result.addProperty("y", minecraft.player.getY()); result.addProperty("z", minecraft.player.getZ());
            result.addProperty("yaw", minecraft.player.getYRot()); result.addProperty("pitch", minecraft.player.getXRot());
            result.addProperty("pose", minecraft.player.getPose().name());
            result.addProperty("creative", minecraft.player.isCreative());
            result.addProperty("shift", minecraft.player.isShiftKeyDown());
            result.addProperty("onGround", minecraft.player.onGround());
            Vec3 velocity = minecraft.player.getDeltaMovement();
            JsonObject motion = new JsonObject();
            motion.addProperty("x", velocity.x); motion.addProperty("y", velocity.y); motion.addProperty("z", velocity.z);
            result.add("velocity", motion);
            JsonObject keys = new JsonObject();
            keys.addProperty("forward", minecraft.options.keyUp.isDown());
            keys.addProperty("back", minecraft.options.keyDown.isDown());
            keys.addProperty("left", minecraft.options.keyLeft.isDown());
            keys.addProperty("right", minecraft.options.keyRight.isDown());
            keys.addProperty("jump", minecraft.options.keyJump.isDown());
            keys.addProperty("sneak", minecraft.options.keyShift.isDown());
            keys.addProperty("sprint", minecraft.options.keySprint.isDown());
            result.add("movementKeys", keys);
            result.addProperty("selected", minecraft.player.getInventory().selected);
            result.addProperty("food", minecraft.player.getFoodData().getFoodLevel());
            result.addProperty("health", minecraft.player.getHealth());
            result.addProperty("mainItem", BuiltInRegistries.ITEM.getKey(minecraft.player.getMainHandItem().getItem()).toString());
            Entity vehicle = minecraft.player.getVehicle();
            result.addProperty("vehicle", vehicle == null ? null : vehicle.getStringUUID());
            result.addProperty("vehicleType", vehicle == null ? null : BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()).toString());
            if (vehicle != null) result.addProperty("vehicleAttachmentY", minecraft.player.getVehicleAttachmentPoint(vehicle).y);
            result.addProperty("shouldRiderSit", vehicle != null && vehicle.shouldRiderSit());
        }
        if (minecraft.level != null) {
            result.addProperty("dimension", minecraft.level.dimension().location().toString());
            JsonArray players = new JsonArray();
            minecraft.level.players().forEach(player -> {
                JsonObject entry = new JsonObject();
                entry.addProperty("name", player.getGameProfile().getName());
                entry.addProperty("uuid", player.getStringUUID());
                entry.addProperty("x", player.getX()); entry.addProperty("y", player.getY()); entry.addProperty("z", player.getZ());
                addGeometry(entry, player);
                players.add(entry);
            });
            result.add("players", players);
            List<String> trackedPigs = new ArrayList<>();
            List<String> trackedCarrySeats = new ArrayList<>();
            JsonArray trackedPigBodies = new JsonArray();
            JsonArray trackedHouses = new JsonArray();
            double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
            for (Entity entity : minecraft.level.entitiesForRendering()) {
                if (!entity.isRemoved() && BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString().equals("carryeverything:seat")) {
                    trackedCarrySeats.add(entity.getStringUUID());
                }
                if (entity instanceof HouseBodyEntity body) {
                    JsonObject house = new JsonObject();
                    house.addProperty("id", body.getId());
                    house.addProperty("uuid", body.getStringUUID());
                    house.addProperty("token", body.token() == null ? null : body.token().toString());
                    house.addProperty("removed", body.isRemoved());
                    house.addProperty("initialized", body.initialized());
                    house.addProperty("frozen", body.frozen());
                    house.addProperty("revision", body.revision());
                    JsonObject origin = new JsonObject();
                    origin.addProperty("x", body.getX()); origin.addProperty("y", body.getY()); origin.addProperty("z", body.getZ());
                    house.add("origin", origin);
                    trackedHouses.add(house);
                }
                if (entity.getType() == EntityType.PIG && entity.isAlive()
                        && (observedPigs.isEmpty() || observedPigs.contains(entity.getUUID()))) {
                    trackedPigs.add(entity.getStringUUID());
                    JsonObject pig = new JsonObject();
                    pig.addProperty("uuid", entity.getStringUUID());
                    pig.addProperty("x", entity.getX()); pig.addProperty("y", entity.getY()); pig.addProperty("z", entity.getZ());
                    addGeometry(pig, (net.minecraft.world.entity.LivingEntity) entity);
                    trackedPigBodies.add(pig);
                    var box = entity.getBoundingBox();
                    minX = Math.min(minX, box.minX); minY = Math.min(minY, box.minY); minZ = Math.min(minZ, box.minZ);
                    maxX = Math.max(maxX, box.maxX); maxY = Math.max(maxY, box.maxY); maxZ = Math.max(maxZ, box.maxZ);
                }
            }
            result.add("trackedHouseBodies", trackedHouses);
            trackedCarrySeats.sort(String::compareTo);
            result.add("trackedCarrySeatUuids", JSON.toJsonTree(trackedCarrySeats));
            result.addProperty("trackedHouseBodyCount", trackedHouses.size());
            trackedPigs.sort(String::compareTo);
            result.add("trackedLivingPigUuids", JSON.toJsonTree(trackedPigs));
            result.add("trackedPigEntities", trackedPigBodies);
            if (!trackedPigs.isEmpty()) {
                JsonObject bounds = new JsonObject();
                bounds.addProperty("minX", minX); bounds.addProperty("minY", minY); bounds.addProperty("minZ", minZ);
                bounds.addProperty("maxX", maxX); bounds.addProperty("maxY", maxY); bounds.addProperty("maxZ", maxZ);
                result.add("trackedPigBounds", bounds);
            }
        }
        return result;
    }

    private static void addGeometry(JsonObject result, net.minecraft.world.entity.LivingEntity player) {
        var box = player.getBoundingBox();
        JsonObject bounds = new JsonObject();
        bounds.addProperty("minX", box.minX); bounds.addProperty("minY", box.minY); bounds.addProperty("minZ", box.minZ);
        bounds.addProperty("maxX", box.maxX); bounds.addProperty("maxY", box.maxY); bounds.addProperty("maxZ", box.maxZ);
        result.add("boundingBox", bounds);
        result.addProperty("height", player.getBbHeight());
        result.addProperty("width", player.getBbWidth());
        result.addProperty("scale", player.getAttributeValue(Attributes.SCALE));
        result.addProperty("scaleBase", player.getAttribute(Attributes.SCALE).getBaseValue());
        result.addProperty("health", player.getHealth());
        result.addProperty("blockCollision", player.level().getBlockCollisions(player, box.deflate(0.002)).iterator().hasNext());
        result.addProperty("noPhysics", player.noPhysics);
        result.addProperty("inWall", player.isInWall());
        result.addProperty("inLava", player.isInLava());
        result.addProperty("onFire", player.isOnFire());
        result.addProperty("pose", player.getPose().name());
        result.addProperty("passenger", player.isPassenger());
        Entity vehicle = player.getVehicle();
        result.addProperty("vehicle", vehicle == null ? null : vehicle.getStringUUID());
        result.addProperty("vehicleType", vehicle == null ? null : BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()).toString());
        result.addProperty("shouldRiderSit", vehicle != null && vehicle.shouldRiderSit());
    }

    private static void writeState(Minecraft minecraft) throws IOException { writeJson(control.resolve("state.json"), state(minecraft)); }

    private static void writeJson(Path file, JsonObject data) throws IOException {
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temporary, JSON.toJson(data), StandardCharsets.UTF_8);
        try { Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException ignored) { Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING); }
    }

    private static void trace(String kind, JsonObject data) throws IOException {
        JsonObject row = new JsonObject();
        row.addProperty("kind", kind);
        row.addProperty("wallMillis", System.currentTimeMillis());
        row.add("data", data);
        Files.writeString(control.resolve("events.jsonl"), JSON.toJson(row) + "\n", StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private static String operation() { return active.get("op").getAsString(); }
    private static boolean flag(JsonObject object, String key) { return object.has(key) && object.get(key).getAsBoolean(); }
    private static int integer(JsonObject object, String key, int fallback) { return object.has(key) ? object.get(key).getAsInt() : fallback; }
    private static float number(JsonObject object, String key, float fallback) { return object.has(key) ? object.get(key).getAsFloat() : fallback; }
    private static InteractionHand hand(JsonObject object) { return flag(object, "offhand") ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND; }
    private static BlockPos position(JsonObject object) { return new BlockPos(object.get("x").getAsInt(), object.get("y").getAsInt(), object.get("z").getAsInt()); }
    private static Direction face(JsonObject object) { return Direction.valueOf(object.has("face") ? object.get("face").getAsString() : "UP"); }

    private static Entity target(Minecraft minecraft, String id) {
        UUID uuid = UUID.fromString(id);
        for (Entity entity : minecraft.level.entitiesForRendering()) if (entity.getUUID().equals(uuid)) return entity;
        throw new IllegalArgumentException("Target is not tracked by the actual client: " + id);
    }

    private static void aim(Minecraft minecraft, Vec3 position) {
        Vec3 delta = position.subtract(minecraft.player.getEyePosition());
        minecraft.player.setYRot((float) Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90);
        minecraft.player.setXRot((float) -Math.toDegrees(Math.atan2(delta.y, Math.sqrt(delta.x * delta.x + delta.z * delta.z))));
    }
}
