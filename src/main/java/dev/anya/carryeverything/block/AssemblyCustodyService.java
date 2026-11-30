package dev.anya.carryeverything.block;

import com.mojang.logging.LogUtils;
import dev.anya.carryeverything.block.AssemblyCustodyJournal.Cell;
import dev.anya.carryeverything.block.AssemblyCustodyJournal.Entry;
import dev.anya.carryeverything.block.BlockCarryService.Result;
import dev.anya.carryeverything.house.PlacementLedger;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.slf4j.Logger;

/** Server-only, bounded house custody. The moving body receives state/shape views, never payloads. */
public final class AssemblyCustodyService {
    public enum AssemblyPhase { PREPARED, CAPTURING, HELD, PLACING, COMMITTED, RECOVERY }
    public record HouseBlock(BlockPos offset, BlockState state) {
        public HouseBlock { offset = offset.immutable(); }
    }
    public record CandidateView(UUID candidateId, ResourceKey<Level> dimension, BlockPos sourceOrigin,
                                BlockPos size, int blockCount, int estimatedPickupTicks,
                                boolean containsSpawner, List<HouseBlock> cells) {
        public CandidateView { sourceOrigin = sourceOrigin.immutable(); size = size.immutable(); cells = List.copyOf(cells); }
    }
    public record Preparation(Result result, Optional<CandidateView> candidate) {}
    public record CustodyView(UUID token, UUID owner, AssemblyPhase phase, ResourceKey<Level> dimension,
                              BlockPos sourceOrigin, Optional<BlockPos> destinationOrigin,
                              Vec3 lastSafeOrigin, BlockPos size, int blockCount,
                              boolean containsSpawner, String recoveryReason) {
        public CustodyView {
            sourceOrigin = sourceOrigin.immutable(); size = size.immutable();
            destinationOrigin = destinationOrigin.map(BlockPos::immutable);
        }
    }
    public record BodyView(UUID token, UUID owner, ResourceKey<Level> dimension, Vec3 origin,
                           BlockPos size, boolean containsSpawner, List<HouseBlock> cells) {
        public BodyView { size = size.immutable(); cells = List.copyOf(cells); }
    }
    public record Rules(boolean enabled, int maxBlocks, int maxAxis, int maxPickupTicks, int candidateLifetimeTicks) {
        public Rules {
            maxBlocks = Math.clamp(maxBlocks, 1, 64); maxAxis = Math.clamp(maxAxis, 1, 16);
            maxPickupTicks = Math.clamp(maxPickupTicks, 20, 72000);
            candidateLifetimeTicks = Math.clamp(candidateLifetimeTicks, 20, 12000);
        }
        public static Rules defaults() { return new Rules(false, 64, 8, 12000, 1200); }
    }
    public interface AssemblyBridge {
        String carrierDenial(ServerPlayer actor);
        String captureDenial(ServerPlayer actor, CandidateView candidate, Vec3 initialBodyOrigin);
        void beforeSourceMutation(MinecraftServer server, UUID token);
        String placementDenial(ServerPlayer actor, BodyView body, BlockPos destinationOrigin);
        String poseDenial(ServerPlayer actor, BodyView body, Vec3 proposedOrigin);
        void publish(BodyView body);
        void suspend(MinecraftServer server, UUID token, String reason);
        void worldPlaced(MinecraftServer server, UUID token, BlockPos destinationOrigin);
        void retire(MinecraftServer server, UUID token);
    }

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String RECEIPT = "carryeverything:placement_receipt";
    private static volatile Rules rules = Rules.defaults();
    private static volatile AssemblyBridge bridge;
    private static final Map<MinecraftServer, Map<UUID, Candidate>> CANDIDATES = new WeakHashMap<>();
    private static final Map<MinecraftServer, Map<UUID, Lift>> PENDING = new WeakHashMap<>();

    private static final class Candidate {
        final UUID id = UUID.randomUUID();
        final UUID owner;
        final ResourceKey<Level> dimension;
        final BlockPos source, size, seed;
        final Direction face;
        final List<BlockMoveSnapshots.Snapshot> snapshots;
        final int estimate;
        final long expires;
        Candidate(ServerPlayer actor, BlockPos source, BlockPos size, BlockPos seed, Direction face,
                  List<BlockMoveSnapshots.Snapshot> snapshots, int estimate) {
            this.owner = actor.getUUID(); this.dimension = actor.level().dimension();
            this.source = source.immutable(); this.size = size.immutable(); this.seed = seed.immutable(); this.face = face;
            this.snapshots = List.copyOf(snapshots); this.estimate = estimate;
            this.expires = actor.serverLevel().getGameTime() + rules.candidateLifetimeTicks();
        }
        CandidateView view() {
            return new CandidateView(id, dimension, source, size, snapshots.size(), estimate,
                    snapshots.stream().anyMatch(s -> s.state.is(Blocks.SPAWNER)),
                    snapshots.stream().map(s -> new HouseBlock(s.source.subtract(source), s.state)).toList());
        }
    }
    private static final class Lift {
        final Candidate candidate;
        final ItemStack tool;
        final Vec3 start, overhead;
        int cell, cellTicks, totalTicks;
        double progress;
        Lift(ServerPlayer actor, Candidate candidate, Vec3 overhead) {
            this.candidate = candidate; this.tool = actor.getMainHandItem().copy(); this.start = actor.position(); this.overhead = overhead;
        }
    }
    private AssemblyCustodyService() {}

    public static void configure(Rules updated, AssemblyBridge integration) { rules = updated; bridge = integration; }
    public static Rules rules() { return rules; }

    public static Preparation prepare(ServerPlayer actor, BlockPos seed, Direction face, Collection<BlockPos> selected) {
        try {
            String denied = carrierDenial(actor);
            if (denied != null) return preparationDenied(denied);
            if (hasCustody(actor) || BlockCarryService.hasBlock(actor)) return preparationDenied("Resolve your existing block or house custody first.");
            if (!aimedAt(actor, seed)) return preparationDenied("Identify a source block within your normal reach.");
            if (selected == null || selected.isEmpty() || selected.size() > 4096) return preparationDenied("The house selection is empty or exceeds the bounded scan size.");
            ServerLevel level = actor.serverLevel();
            Set<BlockPos> unique = new HashSet<>();
            for (BlockPos position : selected) {
                if (position == null || !level.hasChunkAt(position)) return preparationDenied("Every selected chunk must already be loaded.");
                if (!level.getBlockState(position).isAir()) unique.add(position.immutable());
            }
            if (unique.isEmpty() || unique.size() > rules.maxBlocks()) return preparationDenied("The house exceeds the server's " + rules.maxBlocks() + " block limit.");
            if (!unique.contains(seed) || !connected(unique, seed)) return preparationDenied("Select one connected candidate containing the identified block.");
            int minX = unique.stream().mapToInt(BlockPos::getX).min().orElseThrow(), minY = unique.stream().mapToInt(BlockPos::getY).min().orElseThrow(), minZ = unique.stream().mapToInt(BlockPos::getZ).min().orElseThrow();
            int maxX = unique.stream().mapToInt(BlockPos::getX).max().orElseThrow(), maxY = unique.stream().mapToInt(BlockPos::getY).max().orElseThrow(), maxZ = unique.stream().mapToInt(BlockPos::getZ).max().orElseThrow();
            long width = (long) maxX - minX + 1, height = (long) maxY - minY + 1, depth = (long) maxZ - minZ + 1;
            if (width > rules.maxAxis() || height > rules.maxAxis() || depth > rules.maxAxis())
                return preparationDenied("The house exceeds the server's per-axis bound of " + rules.maxAxis() + ".");
            BlockPos origin = new BlockPos(minX, minY, minZ), size = new BlockPos((int) width, (int) height, (int) depth);
            List<BlockMoveSnapshots.Snapshot> snapshots = new ArrayList<>();
            int bytes = 0; long estimate = 0;
            for (BlockPos position : unique.stream().sorted(Comparator.comparingLong(BlockPos::asLong)).toList()) {
                BlockMoveSnapshots.Snapshot snapshot = BlockMoveSnapshots.capture(actor, level, position, face);
                bytes += BlockCarryService.serializedSize(snapshot.data);
                if (bytes > 4 * 1024 * 1024) return preparationDenied("The selected house exceeds the aggregate safe data limit.");
                snapshots.add(snapshot);
                double increment = progress(actor, snapshot);
                if (!(increment > 0)) return preparationDenied("The current tool cannot do the normal break work for every selected cell.");
                estimate += (long) Math.ceil(1.0 / increment);
            }
            if (estimate > rules.maxPickupTicks()) return preparationDenied("The sum of normal block work exceeds the configured lift time; reduce the selection or use an appropriate tool.");
            if (!enoughDurability(actor, snapshots.size())) return preparationDenied("The selected tool needs enough remaining durability for every cell.");
            Candidate candidate = new Candidate(actor, origin, size, seed, face, snapshots, (int) estimate);
            candidates(actor.getServer()).put(actor.getUUID(), candidate);
            return new Preparation(Result.ok("House candidate ready for your preview and confirmation."), Optional.of(candidate.view()));
        } catch (IOException | RuntimeException ex) {
            LOGGER.warn("House candidate was refused", ex);
            return preparationDenied("House selection could not be verified: " + ex.getMessage());
        }
    }

    public static Result beginCapture(ServerPlayer actor, UUID candidateId, Vec3 initialBodyOrigin) {
        try {
            String denied = carrierDenial(actor);
            if (denied != null) return Result.no(denied);
            if (hasCustody(actor) || BlockCarryService.hasBlock(actor)) return Result.no("Resolve your existing block or house custody first.");
            Candidate candidate = candidates(actor.getServer()).get(actor.getUUID());
            if (candidate == null || !candidate.id.equals(candidateId) || !candidate.owner.equals(actor.getUUID())
                    || candidate.dimension != actor.level().dimension() || candidate.expires < actor.serverLevel().getGameTime())
                return Result.no("That house preview expired or belongs to a different player. Scan again.");
            if (!finite(initialBodyOrigin)) return Result.no("The proposed house position is invalid.");
            denied = validateCandidate(actor, candidate);
            if (denied == null) denied = bridge.captureDenial(actor, candidate.view(), initialBodyOrigin);
            if (denied != null) return Result.no(denied);
            BlockCarryService.cancelPickup(actor);
            pending(actor.getServer()).put(actor.getUUID(), new Lift(actor, candidate, initialBodyOrigin));
            return Result.ok("Lifting house: keep looking at the identified block with the same tool. Every cell contributes its normal break work.");
        } catch (RuntimeException ex) { LOGGER.warn("House lift preflight failed", ex); return Result.no("House lift preflight failed; no blocks were moved."); }
    }

    public static void cancelCapture(ServerPlayer actor) { pending(actor.getServer()).remove(actor.getUUID()); }

    public static void tick(MinecraftServer server) {
        for (var task : new ArrayList<>(pending(server).entrySet())) {
            ServerPlayer actor = server.getPlayerList().getPlayer(task.getKey()); Lift lift = task.getValue();
            if (actor == null || !actor.isAlive()) { pending(server).remove(task.getKey()); continue; }
            try {
                String denied = ongoingDenial(actor, lift);
                if (denied != null) { pending(server).remove(task.getKey()); feedback(actor, denied); continue; }
                lift.totalTicks++; lift.cellTicks++;
                lift.progress += progress(actor, lift.candidate.snapshots.get(lift.cell));
                if (BlockPickupPolicy.complete(lift.progress, lift.cellTicks, BlockCarryService.rules().minimumPickupTicks())) {
                    lift.cell++; lift.cellTicks = 0; lift.progress = 0;
                }
                if (lift.cell == lift.candidate.snapshots.size()) {
                    pending(server).remove(task.getKey()); candidates(server).remove(task.getKey());
                    feedback(actor, finishCapture(actor, lift).message());
                } else if (lift.totalTicks >= rules.maxPickupTicks()) {
                    pending(server).remove(task.getKey()); feedback(actor, "House lift timed out; all source blocks remain in place.");
                } else if (lift.totalTicks % 20 == 0) {
                    feedback(actor, "Lifting house: " + lift.cell + "/" + lift.candidate.snapshots.size() + " cells of normal break work.");
                }
            } catch (RuntimeException ex) {
                pending(server).remove(task.getKey()); LOGGER.error("House warmup was canceled", ex);
                feedback(actor, "House warmup failed; source custody was not acquired.");
            }
        }
        try {
            AssemblyCustodyJournal journal = AssemblyCustodyJournal.get(server);
            boolean checkpoint = false;
            for (Entry entry : journal.entries()) {
                if (entry.phase != AssemblyPhase.HELD || !entry.liveSession) continue;
                ServerPlayer actor = server.getPlayerList().getPlayer(entry.owner);
                String denied = actor == null ? "The house carrier is offline." : transportDenial(actor, entry.token);
                if (denied != null) {
                    entry.liveSession = false; entry.note = denied; checkpoint = true; suspend(server, entry, denied);
                }
                if (entry.poseDirty && server.getTickCount() - entry.lastPoseCheckpoint >= 20) {
                    entry.lastPoseCheckpoint = server.getTickCount(); checkpoint = true;
                }
            }
            if (checkpoint) journal.checkpoint();
        } catch (IOException | RuntimeException ex) { LOGGER.error("House custody checkpoint failed; active bodies must remain frozen", ex); freezeAll(server, "House custody storage could not be verified."); }
    }

    private static Result finishCapture(ServerPlayer actor, Lift lift) {
        AssemblyCustodyJournal journal = null; Entry entry = null;
        ServerLevel level = actor.serverLevel();
        try {
            String denied = ongoingDenial(actor, lift);
            if (denied == null) denied = bridge.captureDenial(actor, lift.candidate.view(), lift.overhead);
            if (denied != null) return Result.no(denied);
            journal = AssemblyCustodyJournal.get(actor.getServer());
            if (journal.get(actor.getUUID()) != null) return Result.no("Another house is already in custody.");
            List<Cell> cells = new ArrayList<>();
            for (BlockMoveSnapshots.Snapshot snapshot : lift.candidate.snapshots) {
                CompoundTag complete = BlockMoveSnapshots.data(level, snapshot.source);
                if (BlockCarryService.serializedSize(complete) > BlockMoveSnapshots.MAX_CELL_BYTES)
                    return Result.no("A house cell exceeded the safe data size during lifting.");
                cells.add(new Cell(snapshot.source.subtract(lift.candidate.source), snapshot.placer, UUID.randomUUID(), snapshot.encodedState, complete));
            }
            entry = new Entry(lift.candidate.id, actor.getUUID(), level.dimension().location().toString(),
                    lift.candidate.source, lift.candidate.size, cells);
            denied = posePolicy(actor, entry, lift.overhead);
            if (denied != null) return Result.no(denied);
            journal.put(entry); journal.checkpoint();
            bridge.beforeSourceMutation(actor.getServer(), entry.token);
            entry.phase = AssemblyPhase.CAPTURING; journal.checkpoint();
            for (int index = 0; index < cells.size(); index++) {
                Cell cell = cells.get(index); BlockPos pos = entry.source.offset(cell.offset);
                BlockState state = BlockMoveSnapshots.state(level, cell.state);
                if (!level.getBlockState(pos).equals(state) || !cell.placer.equals(PlacementLedger.owner(level, pos))
                        || !BlockMoveSnapshots.data(level, pos).equals(cell.data))
                    throw new IllegalStateException("A source cell changed during capture");
                String permission = BlockProtection.check(actor, level, pos, lift.candidate.face, state,
                        CarryBlockPermissionEvent.Operation.PICKUP, BlockCarryService.rules().claimModIds());
                if (permission != null) throw new IllegalStateException(permission);
                if (!level.getBlockState(pos).equals(state) || !cell.placer.equals(PlacementLedger.owner(level, pos))
                        || !BlockMoveSnapshots.data(level, pos).equals(cell.data))
                    throw new IllegalStateException("A protection callback changed the source before removal");
                String currentPolicy = BlockMoveSnapshots.storedDenial(actor, level, pos, state);
                if (currentPolicy != null) throw new IllegalStateException(currentPolicy);
                Entry captured = entry;
                boolean removed = CustodyReservations.mutate(entry.token, level, pos, () -> {
                    level.removeBlockEntity(pos);
                    return state.onDestroyedByPlayer(level, pos, actor, true, level.getFluidState(pos));
                });
                if (!removed || !level.getBlockState(pos).isAir()) {
                    if (level.getBlockState(pos).equals(state)) {
                        BlockMoveSnapshots.restore(level, pos, cell.data);
                        if (BlockMoveSnapshots.matchesRestored(level, pos, cell.data)) PlacementLedger.record(level, pos, cell.placer);
                    }
                    throw new IllegalStateException("The source block's removal rule refused a safe capture");
                }
                CustodyReservations.put(level, pos, captured, index, CustodyReservations.Role.SOURCE);
                PlacementLedger.forget(level, pos);
                if (!actor.isCreative()) actor.getMainHandItem().mineBlock(level, state, pos, actor);
            }
            for (int i = 0; i < cells.size(); i++) if (!CustodyReservations.matches(level, entry.source.offset(cells.get(i).offset), entry, i, CustodyReservations.Role.SOURCE))
                throw new IllegalStateException("A source reservation lost its identity");
            level.getChunkSource().save(true);
            entry.phase = AssemblyPhase.HELD; entry.liveSession = true; entry.note = "";
            entry.lastPoseCheckpoint = actor.getServer().getTickCount();
            journal.checkpoint();
            // The initial proven pose is the source. The bridge must perform a
            // fresh normal-collision lift before recording any overhead pose.
            bridge.publish(view(level, entry, entry.cells));
            return Result.ok("House captured once. Its inventories and spawners remain dormant while you carry it.");
        } catch (IOException | RuntimeException ex) {
            LOGGER.error("House capture interrupted; snapshots and reservations retained", ex);
            if (entry != null && journal != null) {
                // PREPARED means no removal began; CAPTURING retains its
                // explicit per-cell witnesses. Neither is placeable.
                entry.liveSession = false; entry.note = "Capture interrupted: " + ex.getMessage();
                try { journal.checkpoint(); } catch (IOException failed) { LOGGER.error("Could not persist house capture recovery", failed); }
                suspend(actor.getServer(), entry, entry.note);
            }
            return Result.no("House capture stopped. Keep its source area intact and use /carry house status and recover; no second copy can be placed.");
        }
    }

    public static boolean hasCustody(ServerPlayer actor) {
        if (pending(actor.getServer()).containsKey(actor.getUUID())) return true;
        try { return AssemblyCustodyJournal.get(actor.getServer()).get(actor.getUUID()) != null; }
        catch (IOException | RuntimeException ex) { return true; }
    }
    public static boolean hasSpawner(ServerPlayer actor) {
        try {
            Entry entry = AssemblyCustodyJournal.get(actor.getServer()).get(actor.getUUID());
            if (entry != null) return entry.containsSpawner;
            Lift lift = pending(actor.getServer()).get(actor.getUUID());
            return lift != null && lift.candidate.view().containsSpawner();
        } catch (IOException | RuntimeException ex) { return true; }
    }
    public static Optional<CustodyView> status(ServerPlayer actor) {
        try {
            Entry entry = AssemblyCustodyJournal.get(actor.getServer()).get(actor.getUUID());
            return entry == null ? Optional.empty() : Optional.of(new CustodyView(entry.token, entry.owner, entry.phase,
                    dimensionKey(entry.dimension), entry.source, Optional.ofNullable(entry.destination), entry.pose,
                    entry.size, entry.cells.size(), entry.containsSpawner, entry.note));
        } catch (IOException | RuntimeException ex) { LOGGER.error("Could not read house status", ex); return Optional.empty(); }
    }
    public static Optional<BodyView> bodyView(MinecraftServer server, UUID token) {
        try {
            Entry entry = AssemblyCustodyJournal.get(server).byToken(token);
            // State/shape authentication is also useful for frozen disk-loaded
            // bodies. Movement and placement still require live reconciliation.
            if (entry == null || entry.phase != AssemblyPhase.HELD) return Optional.empty();
            ServerLevel level = server.getLevel(dimensionKey(entry.dimension));
            return level == null ? Optional.empty() : Optional.of(view(level, entry, entry.cells));
        } catch (IOException | RuntimeException ex) { return Optional.empty(); }
    }
    public static String transportDenial(ServerPlayer actor, UUID token) {
        try {
            Entry entry = AssemblyCustodyJournal.get(actor.getServer()).get(actor.getUUID());
            if (entry == null || !entry.token.equals(token) || entry.phase != AssemblyPhase.HELD || !entry.liveSession)
                return "This house is frozen pending custody reconciliation.";
            String denied = carrierDenial(actor);
            if (denied != null) return denied;
            if (actor.level().dimension() != dimensionKey(entry.dimension)) return "A bound house cannot change dimension.";
            if (entry.containsSpawner && !actor.isCreative()) return "Spawner house custody is locked until its carrier is in Creative.";
            BlockPos origin = BlockPos.containing(entry.pose);
            for (Cell cell : entry.cells) {
                denied = BlockMoveSnapshots.storedDenial(actor, actor.serverLevel(), origin.offset(cell.offset), BlockMoveSnapshots.state(actor.serverLevel(), cell.state));
                if (denied != null) return denied;
            }
            return null;
        } catch (IOException | RuntimeException ex) { return "House custody could not be verified; movement is locked."; }
    }
    public static Result recordSafePose(ServerPlayer actor, UUID token, Vec3 origin) {
        try {
            String denied = transportDenial(actor, token);
            if (denied != null) return Result.no(denied);
            if (!finite(origin)) return Result.no("The house pose is invalid.");
            AssemblyCustodyJournal journal = AssemblyCustodyJournal.get(actor.getServer()); Entry entry = journal.get(actor.getUUID());
            denied = posePolicy(actor, entry, origin);
            if (denied == null) denied = bridge.poseDenial(actor, view(actor.serverLevel(), entry, entry.cells), origin);
            if (denied != null) return Result.no(denied);
            boolean firstLift = entry.pose.equals(Vec3.atLowerCornerOf(entry.source));
            entry.pose = origin; entry.poseDirty = true;
            if (firstLift || actor.getServer().getTickCount() - entry.lastPoseCheckpoint >= 20) {
                journal.checkpoint(); entry.lastPoseCheckpoint = actor.getServer().getTickCount();
            }
            return Result.ok("Verified house pose recorded.");
        } catch (IOException | RuntimeException ex) {
            LOGGER.error("House pose checkpoint failed", ex);
            freezeAll(actor.getServer(), "House pose storage failed; the body is parked.");
            return Result.no("House pose could not be saved. The body must remain parked.");
        }
    }
    public static Result park(ServerPlayer actor) {
        cancelCapture(actor);
        try {
            AssemblyCustodyJournal journal = AssemblyCustodyJournal.get(actor.getServer()); Entry entry = journal.get(actor.getUUID());
            if (entry == null) return Result.ok("No house custody is active.");
            entry.liveSession = false; entry.note = "House parked; use recover to reconcile and resume.";
            journal.checkpoint(); suspend(actor.getServer(), entry, entry.note);
            return Result.ok(entry.note);
        } catch (IOException | RuntimeException ex) { freezeAll(actor.getServer(), "House custody storage failed."); return Result.no("House storage could not be verified; movement remains locked."); }
    }
    public static void onLogout(ServerPlayer actor) { park(actor); candidates(actor.getServer()).remove(actor.getUUID()); }
    public static void onDeath(ServerPlayer actor) { park(actor); candidates(actor.getServer()).remove(actor.getUUID()); }
    public static void onServerStopping(MinecraftServer server) {
        try {
            AssemblyCustodyJournal journal = AssemblyCustodyJournal.get(server);
            for (Entry entry : journal.entries()) { entry.liveSession = false; suspend(server, entry, "Server stopping; house remains in custody."); }
            journal.checkpoint();
        } catch (IOException | RuntimeException ex) { LOGGER.error("Could not checkpoint house shutdown", ex); }
        finally { PENDING.remove(server); CANDIDATES.remove(server); AssemblyCustodyJournal.unload(server); }
    }

    public static Result place(ServerPlayer actor, UUID token, BlockPos destinationOrigin) {
        AssemblyCustodyJournal journal = null; Entry entry = null;
        try {
            cancelCapture(actor);
            journal = AssemblyCustodyJournal.get(actor.getServer()); entry = journal.get(actor.getUUID());
            if (entry == null || !entry.token.equals(token)) return Result.no("That house custody token does not belong to you.");
            if (entry.phase != AssemblyPhase.HELD || !entry.liveSession) return Result.no("Reconcile this house with recover before attempting placement.");
            String denied = transportDenial(actor, token);
            if (denied != null) return Result.no(denied);
            if (!actor.canInteractWithBlock(destinationOrigin, 0.0)) return Result.no("Choose a house placement origin within your normal reach.");
            ServerLevel level = actor.serverLevel();
            denied = placementPreflight(actor, entry, destinationOrigin, entry.cells, false);
            if (denied != null) return Result.no(denied);
            entry.destination = destinationOrigin.immutable(); entry.phase = AssemblyPhase.PLACING; entry.liveSession = false;
            entry.note = "Placement reserved; only matching cell witnesses may be completed.";
            journal.checkpoint();
            // Materialization is synchronous on the server thread. Keep the
            // bridge's accepted occupant placement plan until worldPlaced.
            boolean returning = entry.destination.equals(entry.source);
            for (int index = 0; index < entry.cells.size(); index++) {
                Cell cell = entry.cells.get(index); BlockPos pos = entry.destination.offset(cell.offset);
                if (returning && !CustodyReservations.matches(level, pos, entry, index, CustodyReservations.Role.SOURCE))
                    throw new IllegalStateException("The original source reservation is missing");
                if (!returning && !level.getBlockState(pos).isAir()) throw new IllegalStateException("Destination changed before reservation");
                CustodyReservations.put(level, pos, entry, index, CustodyReservations.Role.DESTINATION);
            }
            // Make empty-cell ownership durable before materializing any payload.
            level.getChunkSource().save(true);
            return finishPlacement(actor, journal, entry);
        } catch (IOException | RuntimeException ex) {
            LOGGER.error("House placement interrupted; reservation journal retained", ex);
            if (entry != null && journal != null) {
                entry.liveSession = false; entry.note = "Placement interrupted: " + ex.getMessage();
                try { journal.checkpoint(); } catch (IOException failed) { LOGGER.error("Could not persist house placement interruption", failed); }
                suspend(actor.getServer(), entry, entry.note);
            }
            return Result.no("House placement is locked for recovery. Do not retry elsewhere; inspect the recorded token and destination.");
        }
    }

    private static String placementPreflight(ServerPlayer actor, Entry entry, BlockPos destination,
                                             List<Cell> remaining, boolean resuming) {
        ServerLevel level = actor.serverLevel();
        if (actor.level().dimension() != dimensionKey(entry.dimension)) return "A house must be placed in its original dimension.";
        if (!actor.isAlive() || actor.isSpectator() || !actor.getAbilities().mayBuild || actor.isPassenger())
            return "House placement requires an eligible unseated carrier.";
        if (entry.containsSpawner && !actor.isCreative()) return "Only Creative can place or recover a house containing a spawner.";
        if (bridge == null) return "The house collision/protection integration is not ready.";
        boolean returning = destination.equals(entry.source);
        Set<BlockPos> originalCells = new HashSet<>(); for (Cell cell : entry.cells) originalCells.add(entry.source.offset(cell.offset));
        Set<BlockPos> materialCells = new HashSet<>(); for (Cell cell : entry.cells) materialCells.add(destination.offset(cell.offset));
        // Walls can move around an obstruction through an open doorway. The
        // eventual real house must not enclose an unrelated block, fluid, or
        // reservation in its hollow interior. Include already delivered walls
        // in the material set during partial recovery; never mistake them for
        // unknown interior obstructions or recreate them.
        for (int x = 0; x < entry.size.getX(); x++) for (int y = 0; y < entry.size.getY(); y++) for (int z = 0; z < entry.size.getZ(); z++) {
            BlockPos pos = destination.offset(x, y, z);
            if (!level.hasChunkAt(pos) || level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos))
                return "The complete house interior must stay inside loaded world bounds.";
            if (materialCells.contains(pos)) continue;
            if (!level.getBlockState(pos).isAir() || !level.getFluidState(pos).isEmpty())
                return "An unrelated block or fluid occupies the house interior: " + pos.toShortString();
            String reserved = CustodyReservations.denial(level, pos);
            if (reserved != null) return reserved;
        }
        for (Cell cell : remaining) {
            BlockPos pos = destination.offset(cell.offset);
            if (!level.hasChunkAt(pos) || level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos))
                return "Every house destination cell must be inside loaded world bounds.";
            if (!returning && originalCells.contains(pos)) return "Partial overlap with the reserved source is unsupported; choose a clear destination or the exact original origin.";
            int index = entry.cells.indexOf(cell);
            boolean marker = CustodyReservations.matches(level, pos, entry, index,
                    resuming ? CustodyReservations.Role.DESTINATION : CustodyReservations.Role.SOURCE);
            if (!(resuming || returning) && !level.getBlockState(pos).isAir()) return "A block or fluid occupies the house destination.";
            if ((resuming || returning) && !marker) return "The exact reservation for this house cell is missing.";
            if (!resuming && !returning) {
                String reserved = CustodyReservations.denial(level, pos);
                if (reserved != null) return reserved;
            }
            BlockState state = BlockMoveSnapshots.state(level, cell.state);
            String denied = BlockMoveSnapshots.storedDenial(actor, level, pos, state);
            if (denied != null) return denied;
            if (!state.canSurvive(level, pos)) return "A selected state needs unsupported placement support: " + pos.toShortString();
            denied = BlockProtection.check(actor, level, pos, Direction.UP, state, CarryBlockPermissionEvent.Operation.PLACE, BlockCarryService.rules().claimModIds());
            if (denied != null) return denied;
        }
        return bridge.placementDenial(actor, view(level, entry, remaining), destination);
    }

    private static Result finishPlacement(ServerPlayer actor, AssemblyCustodyJournal journal, Entry entry) throws IOException {
        ServerLevel level = actor.serverLevel();
        if (entry.phase != AssemblyPhase.PLACING || entry.destination == null) return Result.no("This transaction has no resumable placement.");
        for (int index = 0; index < entry.cells.size(); index++) {
            Cell cell = entry.cells.get(index); BlockPos pos = entry.destination.offset(cell.offset);
            if (cell.delivered) continue;
            if (receiptMatches(level, pos, cell)) continue;
            if (!CustodyReservations.matches(level, pos, entry, index, CustodyReservations.Role.DESTINATION))
                throw new IllegalStateException("No conclusive marker or receipt for destination cell " + index);
            BlockState state = BlockMoveSnapshots.state(level, cell.state);
            String denied = BlockMoveSnapshots.storedDenial(actor, level, pos, state);
            if (denied == null) denied = BlockProtection.check(actor, level, pos, Direction.UP, state,
                    CarryBlockPermissionEvent.Operation.PLACE, BlockCarryService.rules().claimModIds());
            if (denied != null) return stopPlacement(actor, journal, entry, denied);
            BlockSnapshot before = BlockSnapshot.create(level.dimension(), level, pos);
            CustodyReservations.mutate(entry.token, level, pos, () -> {
                level.removeBlockEntity(pos);
                if (!level.setBlock(pos, state, Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS)
                        || !level.getBlockState(pos).equals(state)) throw new IllegalStateException("World refused the exact saved block state");
                return true;
            });
            CompoundTag emptyPayload = BlockMoveSnapshots.data(level, pos);
            var event = new BlockEvent.EntityPlaceEvent(before, level.getBlockState(pos.below()), actor);
            boolean vetoed = CustodyReservations.ownPlacementEvent(entry.token, level, pos, () -> NeoForge.EVENT_BUS.post(event)).isCanceled();
            String currentPolicy = BlockMoveSnapshots.storedDenial(actor, level, pos, state);
            if (vetoed || currentPolicy != null) {
                if (!level.getBlockState(pos).equals(state) || !BlockMoveSnapshots.data(level, pos).equals(emptyPayload))
                    throw new IllegalStateException("A vetoing placement callback changed world data; review is required");
                // No custody payload was installed in this cell. It is safe to
                // replace only this still-empty, verified temporary block.
                CustodyReservations.mutate(entry.token, level, pos, () -> {
                    level.removeBlockEntity(pos);
                    if (!level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS))
                        throw new IllegalStateException("Could not undo a vetoed empty placement");
                    return true;
                });
                CustodyReservations.put(level, pos, entry, index, CustodyReservations.Role.DESTINATION);
                return stopPlacement(actor, journal, entry, currentPolicy == null ? "Normal placement protection denied a house cell." : currentPolicy);
            }
            if (!level.getBlockState(pos).equals(state) || !BlockMoveSnapshots.data(level, pos).equals(emptyPayload))
                throw new IllegalStateException("A placement callback unexpectedly changed the target before payload transfer");
            BlockMoveSnapshots.restore(level, pos, cell.data);
            if (!BlockMoveSnapshots.matchesRestored(level, pos, cell.data)) throw new IllegalStateException("The restored house payload did not match custody");
            BlockEntity entity = level.getBlockEntity(pos);
            if (entity != null) { entity.getPersistentData().putUUID(RECEIPT, cell.receipt); entity.setChanged(); }
            PlacementLedger.record(level, pos, cell.placer);
            cell.installedInSession = true;
            level.sendBlockUpdated(pos, CustodyReservations.isMarker(before.getState()) ? before.getState() : Blocks.AIR.defaultBlockState(), state, Block.UPDATE_ALL);
            // No destructive shape updates are synthesized. Vetted stable
            // states resume their normal world mechanics after commit.
        }
        level.getChunkSource().save(true);
        // This is the durable delivery witness for plain blocks, which cannot
        // store a block-entity receipt. No bit is set before the world barrier.
        for (Cell cell : entry.cells) cell.delivered = true;
        entry.phase = AssemblyPhase.COMMITTED; entry.note = "All cells delivered; source reservation cleanup pending.";
        journal.checkpoint();
        return retireCommitted(actor, journal, entry);
    }

    private static Result stopPlacement(ServerPlayer actor, AssemblyCustodyJournal journal, Entry entry, String reason) throws IOException {
        ServerLevel level = actor.serverLevel();
        if (entry.cells.stream().anyMatch(c -> c.installedInSession)) {
            level.getChunkSource().save(true);
            for (Cell cell : entry.cells) if (cell.installedInSession || receiptMatches(level, entry.destination.offset(cell.offset), cell)) cell.delivered = true;
            journal.checkpoint();
        }
        boolean allMarkers = true;
        for (int i = 0; i < entry.cells.size(); i++) {
            Cell cell = entry.cells.get(i);
            if (cell.delivered || !CustodyReservations.matches(level, entry.destination.offset(cell.offset), entry, i, CustodyReservations.Role.DESTINATION)) { allMarkers = false; break; }
        }
        if (allMarkers) {
            boolean returning = entry.destination.equals(entry.source);
            for (int i = 0; i < entry.cells.size(); i++) {
                BlockPos pos = entry.destination.offset(entry.cells.get(i).offset);
                if (returning) CustodyReservations.put(level, pos, entry, i, CustodyReservations.Role.SOURCE);
                else CustodyReservations.remove(level, pos, entry, i, CustodyReservations.Role.DESTINATION);
            }
            level.getChunkSource().save(true);
            entry.destination = null; entry.phase = AssemblyPhase.HELD; entry.liveSession = false;
            entry.note = reason + " No payload was placed; recover to resume the parked house.";
            journal.checkpoint(); suspend(actor.getServer(), entry, entry.note);
            return Result.no(entry.note);
        }
        entry.note = reason + " Some cells are already real; recover only at the recorded destination.";
        journal.checkpoint(); suspend(actor.getServer(), entry, entry.note);
        return Result.no(entry.note);
    }

    private static Result retireCommitted(ServerPlayer actor, AssemblyCustodyJournal journal, Entry entry) throws IOException {
        if (entry.phase != AssemblyPhase.COMMITTED || entry.cells.stream().anyMatch(c -> !c.delivered))
            throw new IllegalStateException("Cannot retire an assembly without all delivery receipts");
        ServerLevel level = actor.serverLevel();
        // Occupants are released only onto verified real-world geometry. Any
        // callback failure leaves a committed, non-placeable recovery record.
        if (bridge == null) return Result.no("The house is already placed; its body cleanup needs the integration to become ready.");
        bridge.worldPlaced(actor.getServer(), entry.token, entry.destination);
        bridge.retire(actor.getServer(), entry.token);
        if (!entry.destination.equals(entry.source)) {
            for (int i = 0; i < entry.cells.size(); i++) {
                BlockPos source = entry.source.offset(entry.cells.get(i).offset);
                if (!level.hasChunkAt(source)) {
                    entry.note = "House delivered. Load the source chunks to finish reservation cleanup."; journal.checkpoint();
                    return Result.no(entry.note);
                }
                if (CustodyReservations.matches(level, source, entry, i, CustodyReservations.Role.SOURCE))
                    CustodyReservations.remove(level, source, entry, i, CustodyReservations.Role.SOURCE);
                else if (!level.getBlockState(source).isAir()) {
                    entry.note = "House delivered; an unexpected source cell needs review before reservation cleanup: " + source.toShortString();
                    journal.checkpoint(); return Result.no(entry.note);
                }
            }
            level.getChunkSource().save(true);
        }
        journal.remove(entry.owner);
        try { journal.checkpoint(); } catch (IOException ex) { journal.put(entry); throw ex; }
        return Result.ok("House placed as real blocks with its saved states and inventories once.");
    }

    public static Result recover(ServerPlayer actor, UUID token) {
        try {
            cancelCapture(actor);
            AssemblyCustodyJournal journal = AssemblyCustodyJournal.get(actor.getServer()); Entry entry = journal.get(actor.getUUID());
            if (entry == null || !entry.token.equals(token)) return Result.no("That recovery token does not belong to you.");
            if (actor.level().dimension() != dimensionKey(entry.dimension)) return Result.no("Return to the recorded dimension before house recovery.");
            if (!actor.isAlive() || actor.isSpectator() || !actor.getAbilities().mayBuild || actor.isPassenger()) return Result.no("House recovery needs an eligible unseated player.");
            if (entry.containsSpawner && !actor.isCreative()) return Result.no("Spawner house custody remains locked until you are in Creative.");
            ServerLevel level = actor.serverLevel();
            if (entry.phase == AssemblyPhase.COMMITTED) return retireCommitted(actor, journal, entry);
            if (entry.destination != null) {
                if (entry.phase != AssemblyPhase.PLACING) return Result.no("This unexpected placement phase needs administrator review; no cells were recreated.");
                List<Cell> remaining = new ArrayList<>();
                boolean receiptFound = false;
                for (int i = 0; i < entry.cells.size(); i++) {
                    Cell cell = entry.cells.get(i); BlockPos pos = entry.destination.offset(cell.offset);
                    if (!level.hasChunkAt(pos)) return Result.no("Load all recorded destination chunks before recovery.");
                    if (cell.delivered) continue;
                    if (receiptMatches(level, pos, cell)) { receiptFound = true; continue; }
                    if (!CustodyReservations.matches(level, pos, entry, i, CustodyReservations.Role.DESTINATION))
                        return Result.no("Cell " + i + " has no conclusive destination marker or delivery receipt. Custody stays quarantined: " + entry.token);
                    remaining.add(cell);
                }
                if (receiptFound) {
                    level.getChunkSource().save(true);
                    for (Cell cell : entry.cells) if (receiptMatches(level, entry.destination.offset(cell.offset), cell)) cell.delivered = true;
                    journal.checkpoint();
                }
                if (!remaining.isEmpty()) {
                    String denied = placementPreflight(actor, entry, entry.destination, remaining, true);
                    if (denied != null) return Result.no(denied);
                }
                return finishPlacement(actor, journal, entry);
            }
            boolean allMarkers = true, allUntouched = true;
            for (int i = 0; i < entry.cells.size(); i++) {
                Cell cell = entry.cells.get(i); BlockPos pos = entry.source.offset(cell.offset);
                if (!level.hasChunkAt(pos)) return Result.no("Load all recorded source chunks before custody reconciliation.");
                allMarkers &= CustodyReservations.matches(level, pos, entry, i, CustodyReservations.Role.SOURCE);
                allUntouched &= level.getBlockState(pos).equals(BlockMoveSnapshots.state(level, cell.state))
                        && cell.placer.equals(PlacementLedger.owner(level, pos))
                        && BlockCarryService.stablePickupData(BlockMoveSnapshots.data(level, pos)).equals(BlockCarryService.stablePickupData(cell.data));
            }
            if (!allMarkers) {
                if (allUntouched && (entry.phase == AssemblyPhase.PREPARED || entry.phase == AssemblyPhase.CAPTURING)) {
                    journal.remove(entry.owner); try { journal.checkpoint(); } catch (IOException ex) { journal.put(entry); throw ex; }
                    if (bridge != null) bridge.retire(actor.getServer(), entry.token);
                    return Result.ok("The verified original source never left the world. Unused custody was retired.");
                }
                return Result.no("Source capture is incomplete or ambiguous. Matching states or air will not create another house. Review token " + entry.token + ".");
            }
            if (bridge == null || !rules.enabled()) return Result.no("House recovery remains stored until the prototype integration is enabled.");
            String denied = carrierDenial(actor);
            if (denied == null) denied = posePolicy(actor, entry, entry.pose);
            for (Cell cell : entry.cells) {
                if (denied != null) break;
                denied = BlockMoveSnapshots.storedDenial(actor, level, BlockPos.containing(entry.pose).offset(cell.offset), BlockMoveSnapshots.state(level, cell.state));
                if (denied == null && !ClaimProtection.hasAuthorizedClaim(actor, level, entry.source.offset(cell.offset), BlockCarryService.rules().claimModIds()))
                    denied = "Source claim authorization changed; house custody stays parked.";
            }
            if (denied == null) denied = bridge.poseDenial(actor, view(level, entry, entry.cells), entry.pose);
            if (denied != null) return Result.no(denied);
            entry.phase = AssemblyPhase.HELD; entry.liveSession = true; entry.note = "";
            journal.checkpoint();
            bridge.publish(view(level, entry, entry.cells));
            return Result.ok("House custody reconciled from its exact source markers. Resume requires the normal client/occupant checks.");
        } catch (IOException | RuntimeException ex) {
            LOGGER.error("House recovery could not verify a safe operation", ex);
            freezeAll(actor.getServer(), "House recovery could not verify its witnesses.");
            return Result.no("Recovery could not verify the recorded house. Nothing ambiguous was recreated; inspect its status and token.");
        }
    }

    private static boolean receiptMatches(ServerLevel level, BlockPos pos, Cell cell) {
        if (!level.hasChunkAt(pos)) return false;
        BlockEntity entity = level.getBlockEntity(pos);
        return entity != null && entity.getPersistentData().hasUUID(RECEIPT) && cell.receipt.equals(entity.getPersistentData().getUUID(RECEIPT));
    }

    private static String posePolicy(ServerPlayer actor, Entry entry, Vec3 pose) {
        if (!finite(pose) || actor.level().dimension() != dimensionKey(entry.dimension)) return "The house pose is outside its original dimension.";
        BlockPos origin = BlockPos.containing(pose);
        for (Cell cell : entry.cells) {
            BlockPos pos = origin.offset(cell.offset); ServerLevel level = actor.serverLevel();
            if (!level.hasChunkAt(pos) || level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)
                    || !level.mayInteract(actor, pos)) return "The house must remain inside loaded, permitted world bounds.";
            String denied = ClaimProtection.denial(actor, level, pos, CarryBlockPermissionEvent.Operation.PICKUP, BlockCarryService.rules().claimModIds());
            if (denied == null) denied = ClaimProtection.denial(actor, level, pos, CarryBlockPermissionEvent.Operation.PLACE, BlockCarryService.rules().claimModIds());
            if (denied != null) return denied;
        }
        return null;
    }
    private static BodyView view(ServerLevel level, Entry entry, List<Cell> cells) {
        return new BodyView(entry.token, entry.owner, level.dimension(), entry.pose, entry.size, entry.containsSpawner,
                cells.stream().map(c -> new HouseBlock(c.offset, BlockMoveSnapshots.state(level, c.state))).toList());
    }
    private static ResourceKey<Level> dimensionKey(String id) { return ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id)); }
    private static void suspend(MinecraftServer server, Entry entry, String reason) {
        if (bridge == null) return;
        try { bridge.suspend(server, entry.token, reason); }
        catch (RuntimeException ex) { LOGGER.error("House body suspension callback failed for {}", entry.token, ex); }
    }
    private static void freezeAll(MinecraftServer server, String reason) {
        try { for (Entry entry : AssemblyCustodyJournal.get(server).entries()) { entry.liveSession = false; entry.note = reason; suspend(server, entry, reason); } }
        catch (IOException | RuntimeException ex) { LOGGER.error("Could not enumerate house recovery records", ex); }
    }

    private static String validateCandidate(ServerPlayer actor, Candidate candidate) {
        if (actor.level().dimension() != candidate.dimension || !aimedAt(actor, candidate.seed)) return "Keep the identified house block in sight and normal reach.";
        if (!enoughDurability(actor, candidate.snapshots.size())) return "The tool no longer has enough durability for this house.";
        for (BlockMoveSnapshots.Snapshot snapshot : candidate.snapshots) {
            if (!BlockMoveSnapshots.unchanged(actor.serverLevel(), snapshot)) return "A house cell, inventory or provenance changed; scan and confirm again.";
            String denied = BlockMoveSnapshots.sourceDenial(actor, actor.serverLevel(), snapshot.source, candidate.face);
            if (denied != null) return denied;
            if (!BlockMoveSnapshots.unchanged(actor.serverLevel(), snapshot)) return "A protection callback changed the selected source; scan again.";
        }
        return null;
    }
    private static String ongoingDenial(ServerPlayer actor, Lift lift) {
        String denied = carrierDenial(actor);
        if (denied != null) return denied;
        if (actor.position().distanceToSqr(lift.start) > 0.09 || !ItemStack.matches(actor.getMainHandItem(), lift.tool))
            return "House lift canceled: your position or tool changed.";
        if (BlockCarryService.hasBlock(actor)) return "House lift canceled: another block entered your custody.";
        return validateCandidate(actor, lift.candidate);
    }
    private static String carrierDenial(ServerPlayer actor) {
        if (!rules.enabled() || bridge == null) return "The walking-house prototype is disabled by this server.";
        if (!actor.isAlive() || actor.isSpectator() || !actor.getAbilities().mayBuild) return "Your current state cannot carry a house.";
        if (actor.isPassenger()) return "The house prototype requires an unseated carrier.";
        return bridge.carrierDenial(actor);
    }
    private static double progress(ServerPlayer actor, BlockMoveSnapshots.Snapshot snapshot) {
        double raw = snapshot.state.is(Blocks.SPAWNER) && actor.isCreative()
                ? 1.0 / BlockCarryService.rules().minimumPickupTicks()
                : snapshot.state.getDestroyProgress(actor, actor.level(), snapshot.source);
        return BlockPickupPolicy.tickProgress(raw, BlockCarryService.rules().minimumPickupTicks());
    }
    private static boolean enoughDurability(ServerPlayer actor, int cells) {
        ItemStack tool = actor.getMainHandItem();
        return actor.isCreative() || !tool.isDamageableItem() || tool.getMaxDamage() - tool.getDamageValue() > 2L * cells;
    }
    private static boolean aimedAt(ServerPlayer actor, BlockPos pos) {
        if (!actor.canInteractWithBlock(pos, 0.0) || !actor.serverLevel().hasChunkAt(pos)) return false;
        Vec3 eye = actor.getEyePosition();
        var hit = actor.level().clip(new ClipContext(eye,
                eye.add(actor.getLookAngle().scale(actor.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE))),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, actor));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos);
    }
    private static boolean connected(Set<BlockPos> positions, BlockPos seed) {
        Set<BlockPos> seen = new HashSet<>(); ArrayDeque<BlockPos> todo = new ArrayDeque<>(); todo.add(seed); seen.add(seed);
        while (!todo.isEmpty()) { BlockPos p = todo.removeFirst(); for (Direction direction : Direction.values()) {
            BlockPos next = p.relative(direction); if (positions.contains(next) && seen.add(next)) todo.add(next);
        } }
        return seen.size() == positions.size();
    }
    private static boolean finite(Vec3 position) { return position != null && Double.isFinite(position.x) && Double.isFinite(position.y) && Double.isFinite(position.z); }
    private static void feedback(ServerPlayer actor, String message) { actor.displayClientMessage(Component.literal(message), true); }
    private static Preparation preparationDenied(String message) { return new Preparation(Result.no(message), Optional.empty()); }
    private static Map<UUID, Candidate> candidates(MinecraftServer server) { return CANDIDATES.computeIfAbsent(server, ignored -> new HashMap<>()); }
    private static Map<UUID, Lift> pending(MinecraftServer server) { return PENDING.computeIfAbsent(server, ignored -> new HashMap<>()); }
}
