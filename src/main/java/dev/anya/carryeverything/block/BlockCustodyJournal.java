package dev.anya.carryeverything.block;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Synchronously persisted custody records. Unlike SavedData.save, write failures propagate
 * before world removal. A temporary file + forced atomic rename prevents a partial journal
 * from replacing the previous committed version. Never stores a second usable inventory item.
 */
final class BlockCustodyJournal {
    enum Phase { PREPARED, HELD, PLACING, RECOVERY }
    static final class Entry {
        final UUID token;
        final UUID owner;
        final String sourceDimension;
        final BlockPos source;
        final CompoundTag state;
        final CompoundTag blockEntity;
        Phase phase;
        String destinationDimension = "";
        BlockPos destination = BlockPos.ZERO;
        String note = "";
        boolean liveSession;

        Entry(UUID token, UUID owner, String sourceDimension, BlockPos source,
              CompoundTag state, CompoundTag blockEntity, Phase phase, boolean liveSession) {
            this.token = token;
            this.owner = owner;
            this.sourceDimension = sourceDimension;
            this.source = source.immutable();
            this.state = state.copy();
            this.blockEntity = blockEntity.copy();
            this.phase = phase;
            this.liveSession = liveSession;
        }
        CompoundTag save() {
            CompoundTag out = new CompoundTag();
            out.putUUID("token", token); out.putUUID("owner", owner);
            out.putString("sourceDimension", sourceDimension); out.putLong("source", source.asLong());
            out.put("state", state.copy()); out.put("blockEntity", blockEntity.copy());
            out.putString("phase", phase.name());
            out.putString("destinationDimension", destinationDimension); out.putLong("destination", destination.asLong());
            out.putString("note", note);
            return out;
        }
        static Entry load(CompoundTag in) throws IOException {
            try {
                Entry entry = new Entry(in.getUUID("token"), in.getUUID("owner"), in.getString("sourceDimension"),
                        BlockPos.of(in.getLong("source")), in.getCompound("state"), in.getCompound("blockEntity"),
                        Phase.valueOf(in.getString("phase")), false);
                entry.destinationDimension = in.getString("destinationDimension");
                entry.destination = BlockPos.of(in.getLong("destination"));
                entry.note = in.getString("note");
                return entry;
            } catch (RuntimeException ex) {
                throw new IOException("Invalid carry block custody record; leaving the journal unchanged", ex);
            }
        }
    }

    private static final Map<MinecraftServer, BlockCustodyJournal> INSTANCES = new WeakHashMap<>();
    private final Path file;
    private final Map<UUID, Entry> byOwner = new HashMap<>();

    private BlockCustodyJournal(Path file) throws IOException {
        this.file = file;
        if (!Files.exists(file)) return;
        CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.create(64L * 1024 * 1024));
        if (root.getInt("version") != 1) throw new IOException("Unrecognized carry block journal version");
        ListTag entries = root.getList("entries", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = Entry.load(entries.getCompound(i));
            if (byOwner.putIfAbsent(entry.owner, entry) != null) throw new IOException("Duplicate block custody owner");
        }
    }

    static synchronized BlockCustodyJournal get(MinecraftServer server) throws IOException {
        BlockCustodyJournal found = INSTANCES.get(server);
        if (found != null) return found;
        Path file = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve("carryeverything-block-custody.dat");
        found = new BlockCustodyJournal(file);
        INSTANCES.put(server, found);
        return found;
    }

    Entry get(UUID owner) { return byOwner.get(owner); }
    Collection<Entry> entries() { return java.util.List.copyOf(byOwner.values()); }
    void put(Entry entry) { byOwner.put(entry.owner, entry); }
    void remove(UUID owner) { byOwner.remove(owner); }

    void checkpoint() throws IOException {
        CompoundTag root = new CompoundTag();
        root.putInt("version", 1);
        ListTag entries = new ListTag();
        byOwner.values().stream().sorted(java.util.Comparator.comparing(e -> e.owner.toString()))
                .forEach(e -> entries.add(e.save()));
        root.put("entries", entries);
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(raw)) { NbtIo.write(root, out); }
        if (raw.size() > 48 * 1024 * 1024) throw new IOException("Carry custody journal reached its safe size limit");
        Files.createDirectories(file.getParent());
        Path temporary = file.resolveSibling(file.getFileName() + ".next");
        NbtIo.writeCompressed(root, temporary);
        try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) { channel.force(true); }
        try {
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ex) {
            // Refuse to remove blocks on a filesystem that cannot commit this journal atomically.
            throw new IOException("The world filesystem does not support atomic carry custody writes", ex);
        }
        // Persist the directory entry on platforms that support opening directories. Windows does not.
        try (FileChannel directory = FileChannel.open(file.getParent(), StandardOpenOption.READ)) {
            directory.force(true);
        } catch (java.nio.file.AccessDeniedException | UnsupportedOperationException ignored) {
            // The file itself was forced; this is a documented power-loss limitation on that platform.
        }
    }
}
