package dev.anya.carryeverything.house.network;

import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** Versioned, bounded state/frame messages. No block payload or client-authored origin is accepted by the server. */
public final class HousePayloads {
    public static final int VERSION = 1;
    private HousePayloads() {}
    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("carryeverything", path));
    }
    private static <T> StreamCodec<RegistryFriendlyByteBuf, T> codec(Function<RegistryFriendlyByteBuf, T> read,
                                                                    BiConsumer<RegistryFriendlyByteBuf, T> write) {
        return new StreamCodec<>() {
            @Override public T decode(RegistryFriendlyByteBuf buffer) { return read.apply(buffer); }
            @Override public void encode(RegistryFriendlyByteBuf buffer, T value) { write.accept(buffer, value); }
        };
    }
    private static Vec3 vector(RegistryFriendlyByteBuf buffer) {
        Vec3 result = new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
        if (!Double.isFinite(result.x) || !Double.isFinite(result.y) || !Double.isFinite(result.z))
            throw new IllegalArgumentException("Non-finite house frame");
        return result;
    }
    private static void vector(RegistryFriendlyByteBuf buffer, Vec3 value) {
        buffer.writeDouble(value.x); buffer.writeDouble(value.y); buffer.writeDouble(value.z);
    }

    public record Hello(int protocol, UUID nonce) implements CustomPacketPayload {
        public static final Type<Hello> TYPE = HousePayloads.type("house_hello");
        public static final StreamCodec<RegistryFriendlyByteBuf, Hello> CODEC = codec(
                b -> new Hello(b.readVarInt(), b.readUUID()), (b, p) -> { b.writeVarInt(p.protocol); b.writeUUID(p.nonce); });
        @Override public Type<Hello> type() { return TYPE; }
    }
    public record HelloAck(int protocol, UUID nonce) implements CustomPacketPayload {
        public static final Type<HelloAck> TYPE = HousePayloads.type("house_hello_ack");
        public static final StreamCodec<RegistryFriendlyByteBuf, HelloAck> CODEC = codec(
                b -> new HelloAck(b.readVarInt(), b.readUUID()), (b, p) -> { b.writeVarInt(p.protocol); b.writeUUID(p.nonce); });
        @Override public Type<HelloAck> type() { return TYPE; }
    }
    public record Pose(int entityId, UUID token, long revision, Vec3 origin, boolean frozen) implements CustomPacketPayload {
        public static final Type<Pose> TYPE = HousePayloads.type("house_pose");
        public static final StreamCodec<RegistryFriendlyByteBuf, Pose> CODEC = codec(
                b -> new Pose(b.readVarInt(), b.readUUID(), b.readVarLong(), vector(b), b.readBoolean()),
                (b, p) -> { b.writeVarInt(p.entityId); b.writeUUID(p.token); b.writeVarLong(p.revision); vector(b, p.origin); b.writeBoolean(p.frozen); });
        @Override public Type<Pose> type() { return TYPE; }
    }
    public record Enter(int entityId, UUID token, UUID nonce, long revision, Vec3 origin, Vec3 playerPosition) implements CustomPacketPayload {
        public static final Type<Enter> TYPE = HousePayloads.type("house_enter");
        public static final StreamCodec<RegistryFriendlyByteBuf, Enter> CODEC = codec(
                b -> new Enter(b.readVarInt(), b.readUUID(), b.readUUID(), b.readVarLong(), vector(b), vector(b)),
                (b, p) -> { b.writeVarInt(p.entityId); b.writeUUID(p.token); b.writeUUID(p.nonce); b.writeVarLong(p.revision); vector(b, p.origin); vector(b, p.playerPosition); });
        @Override public Type<Enter> type() { return TYPE; }
    }
    public record EnterAck(UUID token, UUID nonce, long revision) implements CustomPacketPayload {
        public static final Type<EnterAck> TYPE = HousePayloads.type("house_enter_ack");
        public static final StreamCodec<RegistryFriendlyByteBuf, EnterAck> CODEC = codec(
                b -> new EnterAck(b.readUUID(), b.readUUID(), b.readVarLong()),
                (b, p) -> { b.writeUUID(p.token); b.writeUUID(p.nonce); b.writeVarLong(p.revision); });
        @Override public Type<EnterAck> type() { return TYPE; }
    }
    public record Frame(UUID token, long revision) implements CustomPacketPayload {
        public static final Type<Frame> TYPE = HousePayloads.type("house_frame");
        public static final StreamCodec<RegistryFriendlyByteBuf, Frame> CODEC = codec(
                b -> new Frame(b.readUUID(), b.readVarLong()),
                (b, p) -> { b.writeUUID(p.token); b.writeVarLong(p.revision); });
        @Override public Type<Frame> type() { return TYPE; }
    }
    public record Exit(UUID token) implements CustomPacketPayload {
        public static final Type<Exit> TYPE = HousePayloads.type("house_exit");
        public static final StreamCodec<RegistryFriendlyByteBuf, Exit> CODEC = codec(
                b -> new Exit(b.readUUID()), (b, p) -> b.writeUUID(p.token));
        @Override public Type<Exit> type() { return TYPE; }
    }
    public record Fault(UUID token) implements CustomPacketPayload {
        public static final Type<Fault> TYPE = HousePayloads.type("house_fault");
        public static final StreamCodec<RegistryFriendlyByteBuf, Fault> CODEC = codec(
                b -> new Fault(b.readUUID()), (b, p) -> b.writeUUID(p.token));
        @Override public Type<Fault> type() { return TYPE; }
    }
}
