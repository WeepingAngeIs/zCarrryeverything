package dev.anya.carryeverything.block;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.GameMasterBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

/** Server-only safe custody for one block per player, with tool-appropriate timed acquisition. */
public final class BlockCarryService {
    public record Result(boolean success, String message) {
        public static Result ok(String message) { return new Result(true, message); }
        public static Result no(String message) { return new Result(false, message); }
    }
    public record Rules(boolean enabled, boolean allowModdedPlainBlocks, double toughHardness,
                        int minimumPickupTicks, int maximumPickupTicks, List<String> allowedBlocks,
                        List<String> deniedBlocks, List<String> claimModIds) {
        public Rules {
            minimumPickupTicks = Math.max(1, Math.min(1200, minimumPickupTicks));
            maximumPickupTicks = Math.max(minimumPickupTicks, Math.min(72000, maximumPickupTicks));
            toughHardness = Double.isFinite(toughHardness) ? Math.max(0, toughHardness) : 3.0;
            allowedBlocks = List.copyOf(allowedBlocks); deniedBlocks = List.copyOf(deniedBlocks); claimModIds = List.copyOf(claimModIds);
        }
        public static Rules defaults() {
            return new Rules(true, false, 3.0, 6, 12000, List.of(), List.of(), ClaimProtection.KNOWN_CLAIM_MODS);
        }
    }
    private static final Logger LOGGER = LogUtils.getLogger();
    private static volatile Rules rules = Rules.defaults();
    private static final Map<MinecraftServer, Map<UUID, Pickup>> PENDING = new WeakHashMap<>();
    private static final Set<String> HARD_DENY = Set.of(
            "minecraft:bedrock", "minecraft:barrier", "minecraft:reinforced_deepslate", "minecraft:end_portal_frame",
            "minecraft:end_portal", "minecraft:end_gateway", "minecraft:nether_portal", "minecraft:command_block",
            "minecraft:chain_command_block", "minecraft:repeating_command_block", "minecraft:structure_block",
            "minecraft:structure_void", "minecraft:jigsaw", "minecraft:light", "minecraft:trial_spawner",
            "minecraft:vault", "minecraft:piston", "minecraft:sticky_piston", "minecraft:piston_head", "minecraft:moving_piston",
            "minecraft:respawn_anchor", "minecraft:sculk_shrieker", "minecraft:sculk_catalyst", "minecraft:sculk_sensor",
            "minecraft:calibrated_sculk_sensor", "minecraft:tnt", "minecraft:beehive", "minecraft:bee_nest",
            "minecraft:decorated_pot", "minecraft:suspicious_sand", "minecraft:suspicious_gravel");
    private static final Set<String> SAFE_BLOCK_ENTITIES = Set.of(
            "minecraft:chest", "minecraft:barrel", "minecraft:shulker_box", "minecraft:furnace", "minecraft:blast_furnace",
            "minecraft:smoker", "minecraft:hopper", "minecraft:dispenser", "minecraft:dropper", "minecraft:brewing_stand", "minecraft:mob_spawner");
    private static final Set<String> SAFE_MODED_BASE_CLASSES = Set.of(
            "net.minecraft.world.level.block.Block", "net.minecraft.world.level.block.RotatedPillarBlock",
            "net.minecraft.world.level.block.SlabBlock", "net.minecraft.world.level.block.StairBlock",
            "net.minecraft.world.level.block.FenceBlock", "net.minecraft.world.level.block.WallBlock",
            "net.minecraft.world.level.block.GlassBlock", "net.minecraft.world.level.block.StainedGlassBlock",
            "net.minecraft.world.level.block.HalfTransparentBlock");
    private static final String RECEIPT_KEY = "carryeverything:placement_receipt";
    private static final String PLACEMENT_STAMP_KEY = "carryeverything.placement_stamp";

    private static final class Pickup {
        final ResourceKey<Level> dimension;
        final BlockPos pos;
        final Direction face;
        final Vec3 startPosition;
        final ItemStack tool;
        final BlockState state;
        final CompoundTag initialData;
        int ticks;
        double progress;
        Pickup(ServerPlayer player, BlockPos pos, Direction face, BlockState state, CompoundTag data) {
            dimension = player.level().dimension(); this.pos = pos.immutable(); this.face = face;
            startPosition = player.position(); tool = player.getMainHandItem().copy(); this.state = state; initialData = data;
        }
    }
    private BlockCarryService() {}
    public static void configure(Rules updated) { rules = updated; }
    public static Rules rules() { return rules; }

    public static Result beginPickup(ServerPlayer player, BlockPos pos, Direction face) {
        if (AssemblyCustodyService.hasCustody(player)) return Result.no("Resolve or place your house custody before picking up a block.");
        String coexistence=dev.anya.carryeverything.compat.CarryOnCompat.denial(player,player);
        if(coexistence!=null)return Result.no(coexistence);
        if (!rules.enabled()) return Result.no("Block carrying is disabled by the server.");
        if (!hasFreeOffhand(player)) return Result.no("Keep your offhand empty or hold the carry glove there.");
        if (!isAimedAt(player, pos)) return Result.no("Look at a block within your normal reach.");
        Pickup current = pending(player.getServer()).get(player.getUUID());
        if (current != null && current.pos.equals(pos) && current.dimension == player.level().dimension())
            return Result.ok("Keep looking at the block while it is being picked up.");
        ServerLevel level = player.serverLevel();
        BlockState state = level.getBlockState(pos);
        String denied = blockDenial(player, level, pos, state);
        if (denied != null) return Result.no(denied);
        denied = BlockProtection.check(player, level, pos, face, state, CarryBlockPermissionEvent.Operation.PICKUP, rules.claimModIds());
        if (denied != null) return Result.no(denied);
        try {
            BlockCustodyJournal ledger = BlockCustodyJournal.get(player.getServer());
            if (ledger.get(player.getUUID()) != null) return Result.no("You already have a block in custody. Place it or use /carry recover.");
            CompoundTag data = snapshotData(level, pos);
            if (serializedSize(data) > 262144) return Result.no("That block's stored data is too large for safe carrying.");
            pending(player.getServer()).put(player.getUUID(), new Pickup(player, pos, face, state, data));
            return Result.ok("Picking up: keep looking at the block with the same tool. Moving or looking away cancels.");
        } catch (IOException | RuntimeException ex) {
            LOGGER.error("Cannot prepare block custody", ex);
            return Result.no("The custody journal could not be verified. Nothing was moved.");
        }
    }

    public static void tick(MinecraftServer server) {
        Map<UUID, Pickup> pending = pending(server);
        for (var entry : new ArrayList<>(pending.entrySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            Pickup task = entry.getValue();
            if (player == null || !player.isAlive()) { pending.remove(entry.getKey()); continue; }
            String denial = ongoingDenial(player, task);
            if (denial != null) {
                pending.remove(entry.getKey()); player.displayClientMessage(Component.literal(denial), true); continue;
            }
            task.ticks++;
            double increment = task.state.is(Blocks.SPAWNER) && player.isCreative()
                    ? 1.0 / rules.minimumPickupTicks() : task.state.getDestroyProgress(player, player.level(), task.pos);
            task.progress += BlockPickupPolicy.tickProgress(increment, rules.minimumPickupTicks());
            if (BlockPickupPolicy.complete(task.progress, task.ticks, rules.minimumPickupTicks())) {
                pending.remove(entry.getKey());
                Result result = finishPickup(player, task);
                player.displayClientMessage(Component.literal(result.message()), true);
            } else if (task.ticks >= rules.maximumPickupTicks()) {
                pending.remove(entry.getKey());
                player.displayClientMessage(Component.literal("Pickup timed out. Use a suitable tool; nothing was moved."), true);
            } else if (task.ticks % 20 == 0) {
                player.displayClientMessage(Component.literal("Lifting block: " + Math.min(99, (int) (task.progress * 100)) + "%"), true);
            }
        }
    }

    private static String ongoingDenial(ServerPlayer player, Pickup task) {
        if (!rules.enabled()) return "Pickup canceled: block carrying is disabled.";
        if (player.level().dimension() != task.dimension || player.position().distanceToSqr(task.startPosition) > 0.09)
            return "Pickup canceled: you moved.";
        if (!ItemStack.matches(player.getMainHandItem(), task.tool) || !hasFreeOffhand(player)) return "Pickup canceled: your tool changed.";
        if (!isAimedAt(player, task.pos)) return "Pickup canceled: keep the block in sight and within reach.";
        ServerLevel level = player.serverLevel();
        if (level.getBlockState(task.pos) != task.state
                || !stablePickupData(snapshotData(level, task.pos)).equals(stablePickupData(task.initialData)))
            return "Pickup canceled: the block or inventory changed.";
        String denied = blockDenial(player, level, task.pos, task.state);
        if (denied != null) return denied;
        // Every tick: changes to claims, lock state or server permissions cancel before acquisition.
        return BlockProtection.check(player, level, task.pos, task.face, task.state,
                CarryBlockPermissionEvent.Operation.PICKUP, rules.claimModIds());
    }

    private static Result finishPickup(ServerPlayer player, Pickup task) {
        ServerLevel level = player.serverLevel();
        BlockCustodyJournal ledger = null;
        BlockCustodyJournal.Entry entry = null;
        boolean removed = false;
        try {
            String denial = ongoingDenial(player, task);
            if (denial != null) return Result.no(denial);
            ledger = BlockCustodyJournal.get(player.getServer());
            if (ledger.get(player.getUUID()) != null) return Result.no("Another block is already in custody.");
            // Preserve the complete capture-time state, including legitimate live timers.
            CompoundTag capturedData = snapshotData(level, task.pos);
            entry = new BlockCustodyJournal.Entry(UUID.randomUUID(), player.getUUID(), level.dimension().location().toString(),
                    task.pos, NbtUtils.writeBlockState(task.state), capturedData, BlockCustodyJournal.Phase.PREPARED, true);
            ledger.put(entry);
            ledger.checkpoint(); // MUST succeed before removing the source.
            UUID previousPlacementOwner = dev.anya.carryeverything.house.PlacementLedger.owner(level, task.pos);
            BlockEntity original = level.getBlockEntity(task.pos);
            if (original != null) level.removeBlockEntity(task.pos); // Avoid vanilla inventory drops from onRemove.
            boolean accepted = task.state.onDestroyedByPlayer(level, task.pos, player, true, level.getFluidState(task.pos));
            removed = level.getBlockState(task.pos).isAir();
            if (!accepted || !removed) {
                if (level.getBlockState(task.pos) == task.state) restoreData(level, task.pos, capturedData);
                if (level.getBlockState(task.pos) == task.state && snapshotData(level, task.pos).equals(capturedData)) {
                    // A vetoing removal hook may have briefly replaced the block, causing
                    // the world-mutation provenance guard to invalidate its old entry.
                    // Restore only an owner that was actually verified before this attempt.
                    if (previousPlacementOwner != null
                            && !previousPlacementOwner.equals(dev.anya.carryeverything.house.PlacementLedger.owner(level, task.pos)))
                        dev.anya.carryeverything.house.PlacementLedger.record(level, task.pos, previousPlacementOwner);
                    ledger.remove(player.getUUID()); ledger.checkpoint();
                    return Result.no("The block's own removal rule refused pickup; it stayed in place.");
                }
                entry.phase = BlockCustodyJournal.Phase.RECOVERY;
                entry.note = "The block's removal callback changed an unexpected state; administrator review required.";
                ledger.checkpoint();
                return Result.no("The block refused a safe move. Custody is locked for recovery; no duplicate can be placed.");
            }
            // A source chunk barrier precedes the HELD commit so a normal save/restart cannot restore its old copy.
            level.getChunkSource().save(true);
            dev.anya.carryeverything.house.PlacementLedger.forget(level, task.pos);
            entry.phase = BlockCustodyJournal.Phase.HELD;
            ledger.checkpoint();
            if (!player.isCreative()) player.getMainHandItem().mineBlock(level, task.state, task.pos, player);
            return Result.ok("Carrying " + task.state.getBlock().getName().getString() + ". Right-click an empty adjacent space to place it.");
        } catch (IOException | RuntimeException ex) {
            LOGGER.error("Block pickup interrupted; custody remains recoverable", ex);
            if (entry != null && ledger != null) {
                entry.phase = BlockCustodyJournal.Phase.RECOVERY;
                entry.note = "Pickup interrupted: " + ex.getClass().getSimpleName();
                try { ledger.checkpoint(); } catch (IOException retry) { LOGGER.error("Unable to persist recovery marker", retry); }
            }
            return Result.no(removed ? "Pickup paused in custody. Use /carry recover; do not repeat pickup."
                    : "Pickup failed safely. The source or its recovery snapshot remains protected.");
        }
    }

    /** pos is the desired empty cell, rather than the clicked support block. */
    public static Result place(ServerPlayer player, BlockPos pos, Direction face) {
        cancelPickup(player);
        ServerLevel level = player.serverLevel();
        BlockCustodyJournal ledger;
        BlockCustodyJournal.Entry entry;
        try {
            ledger = BlockCustodyJournal.get(player.getServer());
            entry = ledger.get(player.getUUID());
            if (entry == null) return Result.no("You are not carrying a block.");
            if (!entry.liveSession || entry.phase != BlockCustodyJournal.Phase.HELD)
                return Result.no("This block needs reconciliation first. Use /carry recover.");
            BlockState state = decodeState(level, entry.state);
            if (state.is(Blocks.SPAWNER) && !player.isCreative())
                return Result.no("Spawner custody is locked until you are in Creative. Survival cannot place or move it.");
            String denied = placementDenial(player, level, pos, face, state);
            if (denied != null) return Result.no(denied);
            entry.phase = BlockCustodyJournal.Phase.PLACING;
            entry.destinationDimension = level.dimension().location().toString(); entry.destination = pos.immutable();
            ledger.checkpoint();
            BlockSnapshot before = BlockSnapshot.create(level.dimension(), level, pos);
            boolean placed = level.setBlock(pos, state, Block.UPDATE_KNOWN_SHAPE);
            if (!placed || level.getBlockState(pos) != state) {
                entry.phase = BlockCustodyJournal.Phase.RECOVERY; entry.note = "Placement did not produce the requested state.";
                ledger.checkpoint(); return Result.no("Placement was refused. The block remains locked in custody for recovery.");
            }
            // Fire the real post-placement hook with the world state that ordinary protection mods inspect.
            var placeEvent = new BlockEvent.EntityPlaceEvent(before, level.getBlockState(pos.relative(face.getOpposite())), player);
            if (NeoForge.EVENT_BUS.post(placeEvent).isCanceled()) {
                if (level.getBlockState(pos) != state) {
                    entry.phase = BlockCustodyJournal.Phase.RECOVERY;
                    entry.note = "A placement protection callback changed the destination; manual review required.";
                    ledger.checkpoint();
                    return Result.no("Placement changed unexpectedly. Custody is locked for review; no block was overwritten.");
                }
                removeWithoutDrops(level, pos);
                level.getChunkSource().save(true);
                entry.phase = BlockCustodyJournal.Phase.HELD; entry.note = "";
                entry.destinationDimension = ""; ledger.checkpoint();
                return Result.no("Placement protection denied the move; the block is still in your custody.");
            }
            restoreData(level, pos, entry.blockEntity);
            if (!snapshotData(level, pos).equals(relocatedData(entry.blockEntity, pos)))
                throw new IllegalStateException("Placed block entity data did not match the custody snapshot");
            BlockEntity blockEntity = level.getBlockEntity(pos);
            if (blockEntity != null) {
                blockEntity.getPersistentData().putUUID(RECEIPT_KEY, entry.token);
                blockEntity.setChanged();
            }
            level.sendBlockUpdated(pos, Blocks.AIR.defaultBlockState(), state, Block.UPDATE_ALL);
            level.updateNeighborsAt(pos, state.getBlock());
            if (level.getBlockState(pos) != state) throw new IllegalStateException("Placement was invalidated by neighbor updates");
            level.getChunkSource().save(true);
            ledger.remove(player.getUUID());
            try { ledger.checkpoint(); } catch (IOException ex) { ledger.put(entry); throw ex; }
            dev.anya.carryeverything.house.PlacementLedger.record(level, pos, player.getUUID());
            // Keep the receipt on supported block entities: it is a harmless durable ownership witness after a crash.
            return Result.ok("Block placed with its saved state and inventory.");
        } catch (IOException | RuntimeException ex) {
            LOGGER.error("Block placement interrupted; journal retained for reconciliation", ex);
            return Result.no("Placement needs recovery. Do not retry elsewhere; use /carry recover.");
        }
    }

    private static String placementDenial(ServerPlayer player, ServerLevel level, BlockPos pos, Direction face, BlockState state) {
        if (!player.canInteractWithBlock(pos, 0.0)) return "The placement is outside your normal reach.";
        String reserved = reservationDenial(level, pos);
        if (reserved != null) return reserved;
        if (!level.hasChunkAt(pos) || !level.getBlockState(pos).isAir()) return "Choose an empty, loaded space.";
        String prohibited = immutableDenial(level, pos, state);
        if (prohibited != null) return prohibited;
        if (matches(state, rules.deniedBlocks()) || hasTag(state, "carryeverything:denied_blocks"))
            return "That block is currently excluded by the server; its custody was retained.";
        if (!state.canSurvive(level, pos)) return "That saved block state cannot safely stand there.";
        if (!level.isUnobstructed(state, pos, CollisionContext.empty())) return "An entity occupies the placement space.";
        return BlockProtection.check(player, level, pos, face, state, CarryBlockPermissionEvent.Operation.PLACE, rules.claimModIds());
    }

    public static Result recover(ServerPlayer player) {
        try {
            BlockCustodyJournal ledger = BlockCustodyJournal.get(player.getServer());
            BlockCustodyJournal.Entry entry = ledger.get(player.getUUID());
            if (entry == null) return Result.ok("No block recovery is pending.");
            if (entry.state.getString("Name").equals("minecraft:spawner") && !player.isCreative())
                return Result.no("Spawner custody remains locked until you are in Creative.");
            MinecraftServer server = player.getServer();
            ServerLevel source = dimension(server, entry.sourceDimension);
            if (entry.phase == BlockCustodyJournal.Phase.PLACING && !entry.destinationDimension.isEmpty()) {
                ServerLevel destination = dimension(server, entry.destinationDimension);
                if (destination == null || !destination.hasChunkAt(entry.destination)) return Result.no("Load the recorded destination chunk before recovery.");
                BlockEntity existing = destination.getBlockEntity(entry.destination);
                if (existing != null && existing.getPersistentData().hasUUID(RECEIPT_KEY)
                        && existing.getPersistentData().getUUID(RECEIPT_KEY).equals(entry.token)) {
                    ledger.remove(player.getUUID());
                    try { ledger.checkpoint(); } catch (IOException ex) { ledger.put(entry); throw ex; }
                    return Result.ok("The saved placement receipt confirms your block is already at " + entry.destination.toShortString() + ".");
                }
                // Air is not proof that placement never happened: somebody may have mined
                // the block or extracted its contents after an interrupted commit.
                return Result.no("No conclusive placement receipt exists. Recovery is locked; ask an administrator to inspect token " + entry.token + ".");
            }
            if (source == null || !source.hasChunkAt(entry.source)) return Result.no("Load the original source chunk before recovery.");
            if (!source.getBlockState(entry.source).isAir())
                return Result.no("Source is occupied, so recovery will not create another copy. Administrator review is required for token " + entry.token + ".");
            if (entry.phase == BlockCustodyJournal.Phase.RECOVERY && !entry.note.startsWith("Pickup interrupted"))
                return Result.no("An unexpected block callback requires administrator review. Custody token: " + entry.token + ".");
            entry.phase = BlockCustodyJournal.Phase.HELD; entry.liveSession = true; entry.note = "";
            entry.destinationDimension = ""; ledger.checkpoint();
            return Result.ok("Custody reconciled. Your block is ready to place with its original contents.");
        } catch (IOException | RuntimeException ex) {
            LOGGER.error("Block recovery could not verify custody", ex);
            return Result.no("Recovery could not verify the journal. No block was created or deleted.");
        }
    }

    public static void cancelPickup(ServerPlayer player) { pending(player.getServer()).remove(player.getUUID()); }
    public static void onLogout(ServerPlayer player) { cancelPickup(player); }
    public static void onDeath(ServerPlayer player) { cancelPickup(player); }
    public static boolean hasBlock(ServerPlayer player) {
        try { return BlockCustodyJournal.get(player.getServer()).get(player.getUUID()) != null; }
        catch (IOException ex) { return true; } // A damaged journal must not permit a second pickup.
    }
    /** Server checks this before dimension transfer and indirect movement; custody is not a survival loophole. */
    public static boolean hasSpawner(ServerPlayer player) {
        try {
            var entry = BlockCustodyJournal.get(player.getServer()).get(player.getUUID());
            return entry != null && entry.state.getString("Name").equals("minecraft:spawner");
        } catch (IOException ex) { return true; }
    }
    public static Optional<BlockState> heldState(ServerPlayer player) {
        try {
            var entry = BlockCustodyJournal.get(player.getServer()).get(player.getUUID());
            return entry == null || entry.phase != BlockCustodyJournal.Phase.HELD
                    || (entry.state.getString("Name").equals("minecraft:spawner") && !player.isCreative())
                    ? Optional.empty() : Optional.of(decodeState(player.serverLevel(), entry.state));
        } catch (IOException | RuntimeException ex) { return Optional.empty(); }
    }
    public static Optional<UUID> transactionId(ServerPlayer player) {
        try { var entry = BlockCustodyJournal.get(player.getServer()).get(player.getUUID()); return entry == null ? Optional.empty() : Optional.of(entry.token); }
        catch (IOException ex) { return Optional.empty(); }
    }
    public static String describe(ServerPlayer player) {
        try {
            var entry = BlockCustodyJournal.get(player.getServer()).get(player.getUUID());
            if (entry == null) return pending(player.getServer()).containsKey(player.getUUID()) ? "A block pickup is in progress." : "No carried block.";
            return "Block custody " + entry.token + ": " + entry.phase + "; source " + entry.sourceDimension + " " + entry.source.toShortString()
                    + (entry.destinationDimension.isEmpty() ? "" : "; destination " + entry.destinationDimension + " " + entry.destination.toShortString())
                    + (entry.note.isEmpty() ? "" : "; " + entry.note);
        } catch (IOException ex) { return "Block custody journal is unavailable; all new block pickups are blocked."; }
    }

    public static String blockDenial(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state) {
        String reservation = reservationDenial(level, pos);
        if (reservation != null) return reservation;
        String immutable = immutableDenial(level, pos, state);
        if (immutable != null) return immutable;
        String spawner = spawnerDenial(player, level, pos, state);
        if (spawner != null) return spawner;
        boolean creativeSpawner = state.is(Blocks.SPAWNER) && player.isCreative();
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (matches(state, rules.deniedBlocks()) || hasTag(state, "carryeverything:denied_blocks")) return "That block is excluded by the server.";
        boolean explicitAllow = matches(state, rules.allowedBlocks()) || hasTag(state, "carryeverything:allowed_blocks");
        if (!id.getNamespace().equals("minecraft") && !rules.allowModdedPlainBlocks() && !explicitAllow)
            return "This modded block needs a server allow entry before it can be carried.";
        if (!id.getNamespace().equals("minecraft") && !SAFE_MODED_BASE_CLASSES.contains(state.getBlock().getClass().getName()))
            return "That modded block has unverified mechanics and needs a dedicated safe-move adapter.";
        if (!state.canEntityDestroy(level, pos, player)) return "The block is immune to this movement.";
        if (!creativeSpawner && !state.canHarvestBlock(level, pos, player)) return "Use a tool that can normally harvest this block.";
        if (!creativeSpawner && state.getDestroySpeed(level, pos) > rules.toughHardness()
                && (player.getMainHandItem().isEmpty() || player.getMainHandItem().getDestroySpeed(state) <= 1.0F))
            return "This tough block requires an appropriate mining tool and its normal breaking time.";
        BlockEntity be = level.getBlockEntity(pos);
        if (state.hasBlockEntity() && be == null) return "The block entity is not ready; pickup was refused.";
        if (be != null) {
            String beId = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType()).toString();
            if (!SAFE_BLOCK_ENTITIES.contains(beId) || !be.getClass().getName().startsWith("net.minecraft.world.level.block.entity."))
                return "This block entity is unsupported; its contents will remain in the world.";
            CompoundTag data = snapshotData(level, pos);
            if (data.contains("LootTable") || !data.getString("Lock").isEmpty()) return "Unopened loot and locked containers cannot be carried.";
            if (data.contains("neoforge:attachments")) return "This container has additional mod attachments that need a safe-move adapter.";
            CompoundTag persistent = data.getCompound("NeoForgeData").copy();
            for (String ownKey : List.of(RECEIPT_KEY, PLACEMENT_STAMP_KEY)) {
                if (persistent.contains(ownKey) && !persistent.hasUUID(ownKey))
                    return "This container has invalid Carry Everything provenance data.";
                persistent.remove(ownKey);
            }
            if (!persistent.isEmpty()) return "This container has unverified persistent mod data.";
            for (ServerPlayer viewer : level.getServer().getPlayerList().getPlayers()) {
                if (viewer.containerMenu == viewer.inventoryMenu) continue;
                boolean exact = viewer.containerMenu.slots.stream().anyMatch(slot -> slot.container == be);
                if (exact || (viewer.level() == level && viewer.distanceToSqr(Vec3.atCenterOf(pos)) <= 64))
                    return "Close nearby container screens before moving this inventory.";
            }
        }
        return null;
    }

    /** Reusable for future house selection. It does not replace protection/claim checks. */
    public static String spawnerDenial(ServerPlayer actor, ServerLevel level, BlockPos pos, BlockState state) {
        if (!state.is(Blocks.SPAWNER)) return null;
        if (!actor.isCreative()) return "Only Creative players may pick up ordinary spawners.";
        String chain=dev.anya.carryeverything.CarryPolicies.spawnerTransportDenial(actor);
        if(chain!=null)return chain;
        if (level.getBlockEntity(pos) == null
                || level.getBlockEntity(pos).getClass() != net.minecraft.world.level.block.entity.SpawnerBlockEntity.class)
            return "This spawner implementation is unsupported.";
        if (!dev.anya.carryeverything.house.PlacementLedger.wasPlayerPlaced(level, pos))
            return "Only verified player-placed ordinary spawners are eligible; generated or unknown spawners stay protected.";
        return null;
    }

    /** Pending/ambiguous world locations cannot be recaptured into a second custody token. */
    public static String reservationDenial(ServerLevel level, BlockPos pos) {
        String assembly = CustodyReservations.denial(level, pos);
        if (assembly != null) return assembly;
        try {
            String dimension = level.dimension().location().toString();
            for (var entry : BlockCustodyJournal.get(level.getServer()).entries()) {
                if (entry.phase == BlockCustodyJournal.Phase.HELD) continue;
                if (entry.sourceDimension.equals(dimension) && entry.source.equals(pos))
                    return "This source is reserved by an unresolved block-custody transaction.";
                if (entry.destinationDimension.equals(dimension) && entry.destination.equals(pos))
                    return "This destination is reserved by an unresolved block-custody transaction.";
            }
            return null;
        } catch (IOException ex) {
            return "The custody journal could not be verified; no additional block move is safe.";
        }
    }

    /** Non-overridable safety floor: allow tags cannot make protected/immune mechanics movable. */
    public static String immutableDenial(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.isAir() || !level.hasChunkAt(pos)) return "There is no loaded block to carry.";
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        if (HARD_DENY.contains(id) || state.getBlock() instanceof GameMasterBlock || state.getDestroySpeed(level, pos) < 0
                || hasTag(state, "carryeverything:protected_blocks") || hasTag(state, "minecraft:wither_immune")
                || hasTag(state, "c:relocation_not_supported") || hasTag(state, "c:immovable"))
            return "This protected, immune, or unbreakable block cannot be carried.";
        if (!state.getFluidState().isEmpty()) return "Fluid-containing blocks are not supported by basic carry.";
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                || state.hasProperty(BlockStateProperties.BED_PART)
                || (state.hasProperty(BlockStateProperties.CHEST_TYPE) && state.getValue(BlockStateProperties.CHEST_TYPE) != ChestType.SINGLE))
            return "Connected multiblock structures must stay in the world.";
        if ((state.getPistonPushReaction() == PushReaction.DESTROY && !state.hasBlockEntity())
                || state.getBlock() instanceof net.minecraft.world.level.block.FallingBlock)
            return "This block's coupled or gravity mechanics are not supported by basic carry.";
        return null;
    }

    private static Map<UUID, Pickup> pending(MinecraftServer server) { return PENDING.computeIfAbsent(server, ignored -> new HashMap<>()); }
    private static boolean hasFreeOffhand(ServerPlayer player) {
        return player.getOffhandItem().isEmpty() || BuiltInRegistries.ITEM.getKey(player.getOffhandItem().getItem()).toString().equals("carryeverything:carry_glove");
    }
    private static boolean isAimedAt(ServerPlayer player, BlockPos pos) {
        if (!player.canInteractWithBlock(pos, 0.0) || !player.serverLevel().hasChunkAt(pos)) return false;
        Vec3 eye = player.getEyePosition();
        double reach = player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE);
        BlockHitResult hit = player.level().clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(reach)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos);
    }
    static CompoundTag snapshotData(ServerLevel level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        return be == null ? new CompoundTag() : be.saveWithFullMetadata(level.registryAccess());
    }
    static CompoundTag stablePickupData(CompoundTag data) {
        CompoundTag stable = data.copy();
        // Only documented vanilla timers may change during the wait. Items, components,
        // spawner entity data, locks and configuration remain part of the comparison.
        switch (data.getString("id")) {
            case "minecraft:mob_spawner" -> stable.remove("Delay");
            case "minecraft:furnace", "minecraft:blast_furnace", "minecraft:smoker" -> {
                stable.remove("BurnTime"); stable.remove("CookTime"); stable.remove("CookTimeTotal");
            }
            case "minecraft:brewing_stand" -> stable.remove("BrewTime");
            case "minecraft:hopper" -> stable.remove("TransferCooldown");
            default -> { }
        }
        return stable;
    }
    static CompoundTag relocatedData(CompoundTag saved, BlockPos pos) {
        CompoundTag data = saved.copy();
        if (!data.isEmpty()) { data.putInt("x", pos.getX()); data.putInt("y", pos.getY()); data.putInt("z", pos.getZ()); }
        return data;
    }
    static void restoreData(ServerLevel level, BlockPos pos, CompoundTag saved) {
        if (saved.isEmpty()) return;
        CompoundTag data = relocatedData(saved, pos);
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) {
            be = BlockEntity.loadStatic(pos, level.getBlockState(pos), data, level.registryAccess());
            if (be == null) throw new IllegalStateException("Cannot recreate stored block entity");
            level.setBlockEntity(be);
        } else be.loadWithComponents(data, level.registryAccess());
        be.setChanged();
    }
    private static void removeWithoutDrops(ServerLevel level, BlockPos pos) {
        level.removeBlockEntity(pos); level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
    }
    static BlockState decodeState(ServerLevel level, CompoundTag saved) {
        BlockState decoded = NbtUtils.readBlockState(level.registryAccess().lookupOrThrow(Registries.BLOCK), saved);
        if (decoded.isAir()) throw new IllegalStateException("Stored block state is unavailable");
        return decoded;
    }
    private static ServerLevel dimension(MinecraftServer server, String id) {
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id)));
    }
    private static boolean hasTag(BlockState state, String tag) { return state.is(TagKey.create(Registries.BLOCK, ResourceLocation.parse(tag))); }
    static boolean matches(BlockState state, List<String> selectors) {
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        for (String selector : selectors) {
            try { if (selector.startsWith("#") ? hasTag(state, selector.substring(1)) : selector.equals(id)) return true; }
            catch (IllegalArgumentException ignored) { /* Invalid configuration cannot loosen protection. */ }
        }
        return false;
    }
    static int serializedSize(CompoundTag tag) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) { NbtIo.write(tag, out); }
        return bytes.size();
    }
}
