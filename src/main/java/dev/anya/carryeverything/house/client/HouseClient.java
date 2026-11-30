package dev.anya.carryeverything.house.client;

import dev.anya.carryeverything.house.HouseBodyEntity;
import dev.anya.carryeverything.house.HouseCollisions;
import dev.anya.carryeverything.house.HouseEntities;
import dev.anya.carryeverything.house.network.HouseNetwork;
import dev.anya.carryeverything.house.network.HousePayloads;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Ordinary local movement on an authoritative translated floor, with no riding pose or ability changes. */
@EventBusSubscriber(modid = "carryeverything", value = Dist.CLIENT)
public final class HouseClient {
    private static final Map<UUID, HousePayloads.Pose> PENDING_POSES = new LinkedHashMap<>();
    private static HousePayloads.Enter pendingEnter;
    private static Member member;
    private static Object lastLevel;
    private static boolean capabilityAcknowledged;
    private static long frameMarkers, translatedFrames, baselineCorrections, collisionFaults;
    private HouseClient() {}
    private static final class Member {
        final UUID token;
        final int entityId;
        long revision;
        Vec3 origin;
        Member(HousePayloads.Enter enter) {
            token = enter.token(); entityId = enter.entityId(); revision = enter.revision(); origin = enter.origin();
        }
    }

    @EventBusSubscriber(modid = "carryeverything", bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModEvents {
        @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
            HouseNetwork.installClientHandler(HouseClient::receive);
        }
        @SubscribeEvent public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(HouseEntities.BODY.get(), HouseRenderer::new);
        }
    }

    private static void receive(CustomPacketPayload payload) {
        if (payload instanceof HousePayloads.Hello hello) {
            if (hello.protocol() == HousePayloads.VERSION) {
                capabilityAcknowledged = true;
                PacketDistributor.sendToServer(new HousePayloads.HelloAck(HousePayloads.VERSION, hello.nonce()));
            }
        } else if (payload instanceof HousePayloads.Enter enter) {
            pendingEnter = enter;
            attemptEntry();
        } else if (payload instanceof HousePayloads.Pose pose) {
            HouseBodyEntity body = body(pose.entityId(), pose.token());
            if (body == null) {
                PENDING_POSES.put(pose.token(), pose);
                while (PENDING_POSES.size() > 64) PENDING_POSES.remove(PENDING_POSES.keySet().iterator().next());
            } else applyPose(body, pose);
        } else if (payload instanceof HousePayloads.Exit exit) {
            if (member != null && member.token.equals(exit.token())) member = null;
            if (pendingEnter != null && pendingEnter.token().equals(exit.token())) pendingEnter = null;
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            member = null; pendingEnter = null; PENDING_POSES.clear(); lastLevel = null;
            if (minecraft.getConnection() == null) capabilityAcknowledged = false;
            return;
        }
        if (lastLevel != null && lastLevel != minecraft.level) {
            member = null; pendingEnter = null; PENDING_POSES.clear();
        }
        lastLevel = minecraft.level;
        attemptEntry();
        for (HousePayloads.Pose pose : Map.copyOf(PENDING_POSES).values()) {
            HouseBodyEntity body = body(pose.entityId(), pose.token());
            if (body != null) { PENDING_POSES.remove(pose.token()); applyPose(body, pose); }
        }
    }

    private static void attemptEntry() {
        Minecraft minecraft = Minecraft.getInstance();
        HousePayloads.Enter enter = pendingEnter;
        if (enter == null || minecraft.player == null || minecraft.level == null) return;
        HouseBodyEntity body = body(enter.entityId(), enter.token());
        if (body == null) return; // Do not acknowledge until the actual collision view exists.
        body.acceptClientFrame(enter.origin(), enter.revision(), true);
        LocalPlayer player = minecraft.player;
        // Entity tracking and source-cell updates are separate native packets.
        // Wait for both before acknowledging, so an old client-side roof cannot
        // collide with the first lift after its server-side cells were captured.
        for (var shape : body.worldShapes()) for (var world : minecraft.level.getBlockCollisions(null, shape.bounds().deflate(HouseCollisions.EPSILON)))
            if (Shapes.joinIsNotEmpty(shape, world, BooleanOp.AND)) return;
        var targetBounds = player.getBoundingBox().move(enter.playerPosition().subtract(player.position())).deflate(HouseCollisions.EPSILON);
        if (minecraft.level.getBlockCollisions(player, targetBounds).iterator().hasNext()
                || HouseCollisions.intersects(minecraft.level, targetBounds, enter.token())) return;
        // One baseline correction at entry/recovery. Subsequent frames use move(),
        // and native walking/input/packet handling continue normally.
        player.setPos(enter.playerPosition());
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0;
        if (HouseCollisions.supports(body, player.getBoundingBox())) {
            player.setOnGround(true); player.verticalCollisionBelow = true;
        }
        member = new Member(enter);
        pendingEnter = null;
        baselineCorrections++;
        PacketDistributor.sendToServer(new HousePayloads.EnterAck(enter.token(), enter.nonce(), enter.revision()));
    }

    private static HouseBodyEntity body(int entityId, UUID token) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return null;
        Entity entity = minecraft.level.getEntity(entityId);
        return entity instanceof HouseBodyEntity body && body.initialized() && token.equals(body.token()) ? body : null;
    }

    private static void applyPose(HouseBodyEntity body, HousePayloads.Pose pose) {
        if (pose.revision() < body.revision()) return;
        Minecraft minecraft = Minecraft.getInstance();
        Member current = member;
        Vec3 delta = current != null && current.token.equals(pose.token()) ? pose.origin().subtract(current.origin) : Vec3.ZERO;
        body.acceptClientFrame(pose.origin(), pose.revision(), pose.frozen());
        if (current == null || !current.token.equals(pose.token()) || minecraft.player == null) return;
        if (pose.revision() < current.revision) return;
        LocalPlayer player = minecraft.player;
        if (delta.lengthSqr() > 1.0E-12) {
            if (delta.lengthSqr() > 256) { fault(current); return; }
            Vec3 expected = player.position().add(delta), velocity = player.getDeltaMovement();
            float fallDistance = player.fallDistance;
            boolean grounded = player.onGround();
            HouseCollisions.withoutOwnBody(current.token, () -> { player.move(MoverType.SELF, delta); return null; });
            if (player.position().distanceToSqr(expected) > 1.0E-8) { fault(current); return; }
            player.setDeltaMovement(velocity); player.fallDistance = fallDistance;
            if (grounded && HouseCollisions.supports(body, player.getBoundingBox())) {
                player.setOnGround(true); player.verticalCollisionBelow = true;
            }
            translatedFrames++;
        }
        current.origin = pose.origin(); current.revision = pose.revision();
    }
    private static void fault(Member current) {
        collisionFaults++;
        member = null;
        PacketDistributor.sendToServer(new HousePayloads.Fault(current.token));
    }

    /** Injected immediately before each actual vanilla movement packet, never a synthetic movement action. */
    public static void beforeNativeMovement(Packet<?> packet) {
        if (!(packet instanceof ServerboundMovePlayerPacket) || member == null) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.getConnection() == null) return;
        if (body(member.entityId, member.token) == null) { fault(member); return; }
        PacketDistributor.sendToServer(new HousePayloads.Frame(member.token, member.revision));
        frameMarkers++;
    }

    public static Map<String, Object> observe() {
        Map<String, Object> observation = new HashMap<>();
        observation.put("capabilityAcknowledged", capabilityAcknowledged);
        observation.put("token", member == null ? "" : member.token.toString());
        observation.put("revision", member == null ? -1 : member.revision);
        observation.put("pendingEntry", pendingEnter != null);
        observation.put("frameMarkers", frameMarkers);
        observation.put("translatedFrames", translatedFrames);
        observation.put("baselineCorrections", baselineCorrections);
        observation.put("collisionFaults", collisionFaults);
        return Map.copyOf(observation);
    }
}
