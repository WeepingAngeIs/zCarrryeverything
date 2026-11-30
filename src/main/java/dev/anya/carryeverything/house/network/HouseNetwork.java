package dev.anya.carryeverything.house.network;

import dev.anya.carryeverything.house.HouseBodyEntity;
import dev.anya.carryeverything.house.HouseTransport;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Explicit capability and per-membership handshakes; optional channels keep basic carry independent. */
public final class HouseNetwork {
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static Consumer<CustomPacketPayload> clientHandler = ignored -> {};
    private static long rebasedPackets, heldPackets, rejectedFrames;
    private HouseNetwork() {}
    private static final class Session {
        final UUID challenge = UUID.randomUUID();
        final ServerPlayer player;
        boolean capable;
        Membership membership;
        Session(ServerPlayer player) { this.player = player; }
    }
    private static final class Membership {
        final UUID token, nonce = UUID.randomUUID();
        final long startRevision;
        boolean ready;
        long acceptedRevision;
        HousePayloads.Frame pending;
        long pendingTick;
        Membership(UUID token, long revision) { this.token = token; this.startRevision = revision; this.acceptedRevision = revision; }
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(HouseNetwork::payloads);
        NeoForge.EVENT_BUS.addListener(HouseNetwork::login);
        NeoForge.EVENT_BUS.addListener(HouseNetwork::respawn);
        NeoForge.EVENT_BUS.addListener(HouseNetwork::logout);
        NeoForge.EVENT_BUS.addListener(HouseNetwork::tracking);
        NeoForge.EVENT_BUS.addListener(HouseNetwork::stopped);
    }

    private static void payloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1").optional();
        registrar.playToClient(HousePayloads.Hello.TYPE, HousePayloads.Hello.CODEC, (packet, context) -> clientHandler.accept(packet));
        registrar.playToClient(HousePayloads.Pose.TYPE, HousePayloads.Pose.CODEC, (packet, context) -> clientHandler.accept(packet));
        registrar.playToClient(HousePayloads.Enter.TYPE, HousePayloads.Enter.CODEC, (packet, context) -> clientHandler.accept(packet));
        registrar.playToClient(HousePayloads.Exit.TYPE, HousePayloads.Exit.CODEC, (packet, context) -> clientHandler.accept(packet));
        registrar.playToServer(HousePayloads.HelloAck.TYPE, HousePayloads.HelloAck.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) acknowledge(player, packet);
        });
        registrar.playToServer(HousePayloads.EnterAck.TYPE, HousePayloads.EnterAck.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) acknowledgeEntry(player, packet);
        });
        registrar.playToServer(HousePayloads.Frame.TYPE, HousePayloads.Frame.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) frame(player, packet);
        });
        registrar.playToServer(HousePayloads.Fault.TYPE, HousePayloads.Fault.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                Session session = SESSIONS.get(player.getUUID());
                if (session != null && session.player == player && session.capable
                        && session.membership != null && session.membership.token.equals(packet.token()))
                    reject(player, session.membership, "An occupant's client could not confirm the moving floor");
            }
        });
    }

    /** Installed only by the client distribution; common code never loads a Minecraft client class. */
    public static void installClientHandler(Consumer<CustomPacketPayload> handler) { clientHandler = handler; }

    private static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        beginSession(player);
    }
    private static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        beginSession(player);
    }
    private static void beginSession(ServerPlayer player) {
        Session previous = SESSIONS.remove(player.getUUID());
        if (previous != null && previous.membership != null && channels(player))
            PacketDistributor.sendToPlayer(player, new HousePayloads.Exit(previous.membership.token));
        Session session = new Session(player);
        SESSIONS.put(player.getUUID(), session);
        if (channels(player)) PacketDistributor.sendToPlayer(player, new HousePayloads.Hello(HousePayloads.VERSION, session.challenge));
    }
    private static boolean channels(ServerPlayer player) {
        return player.connection != null && player.connection.hasChannel(HousePayloads.Hello.TYPE)
                && player.connection.hasChannel(HousePayloads.HelloAck.TYPE)
                && player.connection.hasChannel(HousePayloads.Pose.TYPE)
                && player.connection.hasChannel(HousePayloads.Enter.TYPE)
                && player.connection.hasChannel(HousePayloads.EnterAck.TYPE)
                && player.connection.hasChannel(HousePayloads.Frame.TYPE)
                && player.connection.hasChannel(HousePayloads.Fault.TYPE)
                && player.connection.hasChannel(HousePayloads.Exit.TYPE);
    }
    private static void acknowledge(ServerPlayer player, HousePayloads.HelloAck packet) {
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && session.player == player && packet.protocol() == HousePayloads.VERSION
                && packet.nonce().equals(session.challenge) && channels(player)) session.capable = true;
    }
    public static boolean capable(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        return session != null && session.player == player && session.capable && channels(player) && player.connection.isAcceptingMessages();
    }
    public static boolean canEnter(ServerPlayer player, HouseBodyEntity body) {
        Session session = SESSIONS.get(player.getUUID());
        return session != null && session.capable && (session.membership == null || session.membership.token.equals(body.token()));
    }

    public static void enter(ServerPlayer player, HouseBodyEntity body) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null || !canEnter(player, body)) { HouseTransport.freeze(body, "An occupant lacks an available house protocol session"); return; }
        Membership membership = new Membership(body.token(), body.revision());
        session.membership = membership;
        PacketDistributor.sendToPlayer(player, new HousePayloads.Enter(body.getId(), body.token(), membership.nonce,
                body.revision(), body.position(), player.position()));
    }
    private static void acknowledgeEntry(ServerPlayer player, HousePayloads.EnterAck packet) {
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && session.player != player) return;
        Membership member = session == null ? null : session.membership;
        if (member == null || !capable(player) || !member.token.equals(packet.token()) || !member.nonce.equals(packet.nonce())
                || member.startRevision != packet.revision()) return;
        Optional<HouseBodyEntity> body = HouseTransport.find(player.level(), member.token);
        if (body.isPresent() && body.get().revision() == packet.revision()) member.ready = true;
    }
    public static boolean readyForMovement(HouseBodyEntity body) {
        for (UUID uuid : HouseTransport.memberIds(body)) {
            Session session = SESSIONS.get(uuid);
            if (session == null || !session.capable || session.membership == null || !session.membership.ready
                    || !session.membership.token.equals(body.token())) return false;
        }
        return true;
    }
    public static void leave(UUID playerId, UUID token) {
        Session session = SESSIONS.get(playerId);
        if (session == null || session.membership == null || !session.membership.token.equals(token)) return;
        session.membership = null;
        if (capable(session.player)) PacketDistributor.sendToPlayer(session.player, new HousePayloads.Exit(token));
    }

    private static void frame(ServerPlayer player, HousePayloads.Frame packet) {
        Session session = SESSIONS.get(player.getUUID());
        Membership member = session == null ? null : session.membership;
        if (member == null || !member.ready || !capable(player)) return;
        if (!member.token.equals(packet.token()) || packet.revision() < member.acceptedRevision) {
            reject(player, member, "An occupant sent an invalid movement frame"); return;
        }
        member.pending = packet;
        member.pendingTick = player.serverLevel().getGameTime();
    }

    /** Called only after PacketUtils has moved the vanilla handler onto its server thread. */
    public static ServerboundMovePlayerPacket rebase(ServerPlayer player, ServerboundMovePlayerPacket packet) {
        if (!validNumbers(player, packet)) return packet; // Preserve vanilla invalid-packet rejection.
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && session.player != player) return packet;
        Membership member = session == null ? null : session.membership;
        if (member == null) return packet;
        if (!member.ready) { heldPackets++; return stationary(player, packet); }
        HousePayloads.Frame marker = member.pending;
        member.pending = null;
        Optional<HouseBodyEntity> found = HouseTransport.find(player.level(), member.token);
        if (marker == null || found.isEmpty() || player.serverLevel().getGameTime() - member.pendingTick > 2) {
            reject(player, member, "An occupant's movement frame was missing or expired");
            return stationary(player, packet);
        }
        HouseBodyEntity body = found.get();
        Optional<Vec3> oldOrigin = HouseTransport.originAt(body, marker.revision());
        if (!marker.token().equals(member.token) || marker.revision() < member.acceptedRevision
                || marker.revision() > body.revision() || oldOrigin.isEmpty()) {
            reject(player, member, "An occupant's movement frame is outside the verified history");
            return stationary(player, packet);
        }
        Vec3 translation = body.position().subtract(oldOrigin.get());
        if (translation.lengthSqr() > 64) {
            reject(player, member, "An occupant fell too far behind the moving house");
            return stationary(player, packet);
        }
        member.acceptedRevision = marker.revision();
        if (!packet.hasPosition()) return packet;
        rebasedPackets++;
        double x = packet.getX(player.getX()) + translation.x;
        double y = packet.getY(player.getY()) + translation.y;
        double z = packet.getZ(player.getZ()) + translation.z;
        return packet.hasRotation()
                ? new ServerboundMovePlayerPacket.PosRot(x, y, z, packet.getYRot(player.getYRot()), packet.getXRot(player.getXRot()), packet.isOnGround())
                : new ServerboundMovePlayerPacket.Pos(x, y, z, packet.isOnGround());
    }
    private static boolean validNumbers(ServerPlayer player, ServerboundMovePlayerPacket packet) {
        return Double.isFinite(packet.getX(player.getX())) && Double.isFinite(packet.getY(player.getY())) && Double.isFinite(packet.getZ(player.getZ()))
                && Float.isFinite(packet.getYRot(player.getYRot())) && Float.isFinite(packet.getXRot(player.getXRot()));
    }
    private static ServerboundMovePlayerPacket stationary(ServerPlayer player, ServerboundMovePlayerPacket packet) {
        return new ServerboundMovePlayerPacket.PosRot(player.getX(), player.getY(), player.getZ(),
                packet.getYRot(player.getYRot()), packet.getXRot(player.getXRot()), player.onGround());
    }
    private static void reject(ServerPlayer player, Membership member, String reason) {
        rejectedFrames++;
        HouseTransport.find(player.level(), member.token).ifPresent(body -> {
            HouseTransport.freeze(body, reason);
            if (member.ready && capable(player)) enter(player, body);
        });
        heldPackets++;
    }

    public static void sendPose(HouseBodyEntity body) {
        if (!(body.level() instanceof ServerLevel level) || body.isRemoved() || !body.isAddedToLevel()) return;
        HousePayloads.Pose packet = new HousePayloads.Pose(body.getId(), body.token(), body.revision(), body.position(), body.frozen());
        // Only explicitly capable recipients receive these optional payloads.
        for (ServerPlayer player : level.players()) if (capable(player)
                && (player.distanceToSqr(body) <= 256.0 * 256.0 || HouseTransport.memberIds(body).contains(player.getUUID())))
            PacketDistributor.sendToPlayer(player, packet);
    }
    private static void tracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof HouseBodyEntity body && capable(player))
            PacketDistributor.sendToPlayer(player, new HousePayloads.Pose(body.getId(), body.token(), body.revision(), body.position(), body.frozen()));
    }
    private static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) SESSIONS.remove(player.getUUID());
    }
    private static void stopped(ServerStoppedEvent event) {
        SESSIONS.clear(); HouseTransport.clear(); rebasedPackets = heldPackets = rejectedFrames = 0;
    }
    public record Observation(boolean capable, UUID token, boolean ready, long revision, long rebasedPackets, long heldPackets, long rejectedFrames) {}
    public static Observation observe(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID()); Membership member = session == null ? null : session.membership;
        return new Observation(capable(player), member == null ? null : member.token, member != null && member.ready,
                member == null ? -1 : member.acceptedRevision, rebasedPackets, heldPackets, rejectedFrames);
    }
}
