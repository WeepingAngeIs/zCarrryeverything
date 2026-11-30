package dev.anya.carryeverything.block;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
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
import net.minecraft.world.phys.Vec3;

/** Separate bounded write-ahead journal; IO failures propagate before destructive operations. */
final class AssemblyCustodyJournal {
    static final class Cell {
        final BlockPos offset;
        final UUID placer;
        final UUID receipt;
        final CompoundTag state;
        final CompoundTag data;
        boolean delivered;
        boolean installedInSession;
        Cell(BlockPos offset, UUID placer, UUID receipt, CompoundTag state, CompoundTag data) {
            this.offset = offset.immutable(); this.placer = placer; this.receipt = receipt;
            this.state = state.copy(); this.data = data.copy();
        }
        CompoundTag save() {
            CompoundTag out = new CompoundTag();
            out.putLong("offset", offset.asLong()); out.putUUID("placer", placer); out.putUUID("receipt", receipt);
            out.put("state", state.copy()); out.put("data", data.copy()); out.putBoolean("delivered", delivered);
            return out;
        }
        static Cell load(CompoundTag in) throws IOException {
            Cell cell = new Cell(BlockPos.of(in.getLong("offset")), in.getUUID("placer"), in.getUUID("receipt"),
                    in.getCompound("state"), in.getCompound("data"));
            cell.delivered = in.getBoolean("delivered");
            if (cell.state.getString("Name").isEmpty() || BlockCarryService.serializedSize(cell.data) > BlockMoveSnapshots.MAX_CELL_BYTES)
                throw new IOException("Invalid assembly cell payload");
            return cell;
        }
    }

    static final class Entry {
        final UUID token;
        final UUID owner;
        final String dimension;
        final BlockPos source;
        final BlockPos size;
        final List<Cell> cells;
        final boolean containsSpawner;
        AssemblyCustodyService.AssemblyPhase phase;
        BlockPos destination;
        Vec3 pose;
        String note = "";
        boolean liveSession;
        boolean poseDirty;
        long lastPoseCheckpoint;

        Entry(UUID token, UUID owner, String dimension, BlockPos source, BlockPos size, List<Cell> cells) {
            this.token = token; this.owner = owner; this.dimension = dimension;
            this.source = source.immutable(); this.size = size.immutable(); this.cells = List.copyOf(cells);
            this.containsSpawner = cells.stream().anyMatch(c -> c.state.getString("Name").equals("minecraft:spawner"));
            this.phase = AssemblyCustodyService.AssemblyPhase.PREPARED;
            this.pose = Vec3.atLowerCornerOf(source);
        }
        CompoundTag save() {
            CompoundTag out = new CompoundTag();
            out.putUUID("token", token); out.putUUID("owner", owner); out.putString("dimension", dimension);
            out.putLong("source", source.asLong()); out.putLong("size", size.asLong()); out.putString("phase", phase.name());
            if (destination != null) out.putLong("destination", destination.asLong());
            out.putDouble("poseX", pose.x); out.putDouble("poseY", pose.y); out.putDouble("poseZ", pose.z);
            out.putString("note", note);
            ListTag encoded = new ListTag(); cells.forEach(c -> encoded.add(c.save())); out.put("cells", encoded);
            return out;
        }
        static Entry load(CompoundTag in) throws IOException {
            ListTag encoded = in.getList("cells", Tag.TAG_COMPOUND);
            if (encoded.isEmpty() || encoded.size() > 64) throw new IOException("Invalid assembly cell count");
            BlockPos size = BlockPos.of(in.getLong("size"));
            if (size.getX() < 1 || size.getY() < 1 || size.getZ() < 1
                    || size.getX() > 16 || size.getY() > 16 || size.getZ() > 16) throw new IOException("Invalid assembly dimensions");
            List<Cell> cells = new ArrayList<>();
            HashSet<BlockPos> positions = new HashSet<>(); HashSet<UUID> receipts = new HashSet<>();
            int dataBytes = 0;
            for (int i = 0; i < encoded.size(); i++) {
                Cell cell = Cell.load(encoded.getCompound(i)); BlockPos p = cell.offset;
                if (p.getX() < 0 || p.getY() < 0 || p.getZ() < 0 || p.getX() >= size.getX() || p.getY() >= size.getY() || p.getZ() >= size.getZ()
                        || !positions.add(p) || !receipts.add(cell.receipt)) throw new IOException("Invalid or duplicate assembly cell");
                dataBytes += BlockCarryService.serializedSize(cell.data);
                if (dataBytes > 4 * 1024 * 1024) throw new IOException("Assembly payload exceeds its bound");
                cells.add(cell);
            }
            Entry entry = new Entry(in.getUUID("token"), in.getUUID("owner"), in.getString("dimension"),
                    BlockPos.of(in.getLong("source")), size, cells);
            if (cells.stream().anyMatch(c -> !c.placer.equals(entry.owner)))
                throw new IOException("Assembly placer provenance does not match its owner");
            entry.phase = AssemblyCustodyService.AssemblyPhase.valueOf(in.getString("phase"));
            if (in.contains("destination", Tag.TAG_LONG)) entry.destination = BlockPos.of(in.getLong("destination"));
            entry.pose = new Vec3(in.getDouble("poseX"), in.getDouble("poseY"), in.getDouble("poseZ"));
            if (!Double.isFinite(entry.pose.x) || !Double.isFinite(entry.pose.y) || !Double.isFinite(entry.pose.z))
                throw new IOException("Invalid assembly pose");
            if ((entry.phase == AssemblyCustodyService.AssemblyPhase.PLACING || entry.phase == AssemblyCustodyService.AssemblyPhase.COMMITTED)
                    && entry.destination == null) throw new IOException("Assembly placement has no recorded destination");
            entry.note = in.getString("note");
            return entry;
        }
    }

    private static final Map<MinecraftServer, AssemblyCustodyJournal> INSTANCES = new WeakHashMap<>();
    private final Path file;
    private final Map<UUID, Entry> byOwner = new HashMap<>();
    private record Position(String dimension, long packed) {}
    private final Map<Position, UUID> reservations = new HashMap<>();
    private boolean reservationIndexDirty = true;

    private AssemblyCustodyJournal(Path file) throws IOException {
        this.file = file;
        if (!Files.exists(file)) return;
        try {
            CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.create(64L * 1024 * 1024));
            if (root.getInt("version") != 1) throw new IOException("Unrecognized assembly custody journal version");
            ListTag entries = root.getList("entries", Tag.TAG_COMPOUND);
            HashSet<UUID> tokens = new HashSet<>(); HashSet<String> reservations = new HashSet<>();
            for (int i = 0; i < entries.size(); i++) {
                Entry entry = Entry.load(entries.getCompound(i));
                if (byOwner.putIfAbsent(entry.owner, entry) != null || !tokens.add(entry.token))
                    throw new IOException("Duplicate assembly owner/token");
                for (Cell cell : entry.cells) {
                    if (!reservations.add(entry.dimension + "/" + entry.source.offset(cell.offset).asLong()))
                        throw new IOException("Overlapping assembly source reservations");
                    if (entry.destination != null && !entry.destination.equals(entry.source)
                            && !reservations.add(entry.dimension + "/" + entry.destination.offset(cell.offset).asLong()))
                        throw new IOException("Overlapping assembly destination reservations");
                }
            }
        } catch (RuntimeException ex) { throw new IOException("Invalid assembly custody journal; original file retained", ex); }
    }

    static synchronized AssemblyCustodyJournal get(MinecraftServer server) throws IOException {
        AssemblyCustodyJournal existing = INSTANCES.get(server);
        if (existing != null) return existing;
        AssemblyCustodyJournal created = new AssemblyCustodyJournal(server.getWorldPath(LevelResource.ROOT)
                .resolve("data").resolve("carryeverything-assembly-custody.dat"));
        INSTANCES.put(server, created); return created;
    }
    static synchronized void unload(MinecraftServer server) { INSTANCES.remove(server); }
    Entry get(UUID owner) { return byOwner.get(owner); }
    Entry byToken(UUID token) { return byOwner.values().stream().filter(e -> e.token.equals(token)).findFirst().orElse(null); }
    Collection<Entry> entries() { return List.copyOf(byOwner.values()); }
    void put(Entry entry) { byOwner.put(entry.owner, entry); reservationIndexDirty = true; }
    void remove(UUID owner) { byOwner.remove(owner); reservationIndexDirty = true; }
    UUID reservedBy(String dimension, BlockPos pos) throws IOException {
        if (reservationIndexDirty) reindex();
        return reservations.get(new Position(dimension, pos.asLong()));
    }
    private void reindex() throws IOException {
        reservations.clear();
        for (Entry entry : byOwner.values()) for (Cell cell : entry.cells) {
            reserve(entry, entry.source.offset(cell.offset));
            if (entry.destination != null) reserve(entry, entry.destination.offset(cell.offset));
        }
        reservationIndexDirty = false;
    }
    private void reserve(Entry entry, BlockPos pos) throws IOException {
        UUID other = reservations.putIfAbsent(new Position(entry.dimension, pos.asLong()), entry.token);
        if (other != null && !other.equals(entry.token)) throw new IOException("Overlapping assembly reservations");
    }

    void checkpoint() throws IOException {
        reservationIndexDirty = true;
        reindex();
        CompoundTag root = new CompoundTag(); root.putInt("version", 1);
        ListTag entries = new ListTag();
        byOwner.values().stream().sorted(java.util.Comparator.comparing(e -> e.owner.toString())).forEach(e -> entries.add(e.save()));
        root.put("entries", entries);
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(raw)) { NbtIo.write(root, out); }
        if (raw.size() > 48 * 1024 * 1024) throw new IOException("Assembly custody journal reached its safe size limit");
        Files.createDirectories(file.getParent());
        Path next = file.resolveSibling(file.getFileName() + ".next");
        NbtIo.writeCompressed(root, next);
        try (FileChannel channel = FileChannel.open(next, StandardOpenOption.WRITE)) { channel.force(true); }
        try { Files.move(next, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException ex) { throw new IOException("Assembly custody needs atomic filesystem writes", ex); }
        try (FileChannel directory = FileChannel.open(file.getParent(), StandardOpenOption.READ)) { directory.force(true); }
        catch (java.nio.file.AccessDeniedException | UnsupportedOperationException ignored) { /* Forced file remains the platform's available guarantee. */ }
        byOwner.values().forEach(e -> e.poseDirty = false);
    }
}
