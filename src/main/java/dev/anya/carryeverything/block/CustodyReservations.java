package dev.anya.carryeverything.block;

import dev.anya.carryeverything.CarryEverything;
import java.io.IOException;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.PistonEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Token/cell witnesses with no movement collision and no inventory. */
public final class CustodyReservations {
    enum Role { SOURCE, DESTINATION }
    private record Scope(UUID token, ServerLevel level, BlockPos position) {}
    private static final ThreadLocal<Scope> MUTATING = new ThreadLocal<>();
    private static final ThreadLocal<Scope> OWN_EVENT = new ThreadLocal<>();
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, CarryEverything.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CarryEverything.MOD_ID);
    private static final DeferredHolder<Block, ReservationBlock> MARKER = BLOCKS.register("custody_reservation",
            () -> new ReservationBlock(BlockBehaviour.Properties.of().strength(-1.0F, 3600000.0F)
                    .noCollission().noOcclusion().pushReaction(PushReaction.BLOCK)));
    private static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ReservationBlockEntity>> MARKER_ENTITY =
            BLOCK_ENTITIES.register("custody_reservation", () -> BlockEntityType.Builder
                    .of(ReservationBlockEntity::new, MARKER.get()).build(null));
    private CustodyReservations() {}

    public static void register(IEventBus bus) {
        BLOCKS.register(bus); BLOCK_ENTITIES.register(bus);
        NeoForge.EVENT_BUS.register(CustodyReservations.class);
    }
    public static boolean isMarker(BlockState state) { return state.getBlock() instanceof ReservationBlock; }

    /** Called by the root Level.setBlock HEAD guard, including commands and mod mutations. */
    public static boolean mayMutate(ServerLevel level, BlockPos position) {
        try {
            UUID owner = AssemblyCustodyJournal.get(level.getServer()).reservedBy(level.dimension().location().toString(), position);
            Scope scope = MUTATING.get();
            if (owner != null) return scope != null && scope.level == level && scope.position.equals(position) && scope.token.equals(owner);
            return !level.hasChunkAt(position) || !isMarker(level.getBlockState(position));
        } catch (IOException | RuntimeException ex) { return false; }
    }

    /** Ordinary basic pickup/selection cannot consume a reservation or an unresolved source. */
    public static String denial(ServerLevel level, BlockPos position) {
        try {
            UUID token = AssemblyCustodyJournal.get(level.getServer()).reservedBy(level.dimension().location().toString(), position);
            if (token != null) return "This cell is reserved by house custody " + token + ".";
            if (level.hasChunkAt(position) && isMarker(level.getBlockState(position))) return "A custody reservation is protected.";
            return null;
        } catch (IOException | RuntimeException ex) { return "House custody could not be verified; this block move is locked."; }
    }

    static <T> T mutate(UUID token, ServerLevel level, BlockPos position, Supplier<T> operation) {
        try {
            if (!token.equals(AssemblyCustodyJournal.get(level.getServer()).reservedBy(level.dimension().location().toString(), position)))
                throw new IllegalStateException("Mutation does not own the exact reserved cell");
        } catch (IOException ex) { throw new IllegalStateException("Cannot verify reserved cell", ex); }
        Scope previous = MUTATING.get();
        MUTATING.set(new Scope(token, level, position.immutable()));
        try { return operation.get(); }
        finally { if (previous == null) MUTATING.remove(); else MUTATING.set(previous); }
    }

    /** Exempts only our reservation listener; all external protection listeners still run. */
    static <T> T ownPlacementEvent(UUID token, ServerLevel level, BlockPos position, Supplier<T> operation) {
        try {
            if (!token.equals(AssemblyCustodyJournal.get(level.getServer()).reservedBy(level.dimension().location().toString(), position)))
                throw new IllegalStateException("Placement event does not own this exact reserved cell");
        } catch (IOException ex) { throw new IllegalStateException("Cannot verify placement event custody", ex); }
        Scope previous = OWN_EVENT.get(); OWN_EVENT.set(new Scope(token, level, position.immutable()));
        try { return operation.get(); }
        finally { if (previous == null) OWN_EVENT.remove(); else OWN_EVENT.set(previous); }
    }

    private static boolean ownPlacementEventExempt(ServerLevel level, BlockPos position) {
        Scope scope = OWN_EVENT.get();
        return scope != null && scope.level == level && scope.position.equals(position);
    }

    private static boolean ownReadOnlyProbe(ServerLevel level, BlockPos position, Entity actor) {
        if (!BlockProtection.isProbing() || !(actor instanceof ServerPlayer player)) return false;
        try {
            AssemblyCustodyJournal journal = AssemblyCustodyJournal.get(level.getServer());
            var entry = journal.get(player.getUUID());
            return entry != null && entry.token.equals(journal.reservedBy(level.dimension().location().toString(), position));
        } catch (IOException | RuntimeException ex) { return false; }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void breaking(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && !ownReadOnlyProbe(level, event.getPos(), event.getPlayer())
                && denial(level, event.getPos()) != null) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void placing(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level && !ownPlacementEventExempt(level, event.getPos())
                && !ownReadOnlyProbe(level, event.getPos(), event.getEntity())
                && denial(level, event.getPos()) != null) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void exploding(ExplosionEvent.Detonate event) {
        if (event.getLevel() instanceof ServerLevel level)
            event.getAffectedBlocks().removeIf(pos -> denial(level, pos) != null);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void piston(PistonEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (denial(level, event.getPos()) != null || denial(level, event.getFaceOffsetPos()) != null) { event.setCanceled(true); return; }
        var resolver = event.getStructureHelper();
        if (resolver == null || !resolver.resolve()) return;
        Direction movement = event.getPistonMoveType().isExtend ? event.getDirection() : event.getDirection().getOpposite();
        for (BlockPos pos : resolver.getToPush()) if (denial(level, pos) != null || denial(level, pos.relative(movement)) != null) {
            event.setCanceled(true); return;
        }
        for (BlockPos pos : resolver.getToDestroy()) if (denial(level, pos) != null) { event.setCanceled(true); return; }
    }

    static boolean matches(ServerLevel level, BlockPos position, AssemblyCustodyJournal.Entry entry, int index, Role role) {
        if (!level.hasChunkAt(position) || !isMarker(level.getBlockState(position))) return false;
        return level.getBlockEntity(position) instanceof ReservationBlockEntity marker
                && marker.version == 1 && entry.token.equals(marker.token) && entry.cells.get(index).receipt.equals(marker.receipt)
                && marker.index == index && marker.role == role;
    }

    static void put(ServerLevel level, BlockPos position, AssemblyCustodyJournal.Entry entry, int index, Role role) {
        mutate(entry.token, level, position, () -> {
            if (!level.getBlockState(position).isAir() && !isMarker(level.getBlockState(position)))
                throw new IllegalStateException("Reservation cannot overwrite a world block");
            level.removeBlockEntity(position);
            if (!level.setBlock(position, MARKER.get().defaultBlockState(), Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS)
                    && !isMarker(level.getBlockState(position))) throw new IllegalStateException("Reservation marker was refused");
            ReservationBlockEntity marker = new ReservationBlockEntity(position, MARKER.get().defaultBlockState());
            marker.token = entry.token; marker.receipt = entry.cells.get(index).receipt; marker.index = index; marker.role = role;
            level.setBlockEntity(marker); marker.setChanged();
            return true;
        });
        if (!matches(level, position, entry, index, role)) throw new IllegalStateException("Reservation marker did not retain its identity");
    }

    static void remove(ServerLevel level, BlockPos position, AssemblyCustodyJournal.Entry entry, int index, Role role) {
        if (!matches(level, position, entry, index, role)) throw new IllegalStateException("Missing reservation witness; no cell was removed");
        mutate(entry.token, level, position, () -> {
            level.removeBlockEntity(position);
            if (!level.setBlock(position, Blocks.AIR.defaultBlockState(), Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS)
                    || !level.getBlockState(position).isAir()) throw new IllegalStateException("Reservation removal failed");
            return true;
        });
    }

    public static final class ReservationBlock extends Block implements EntityBlock {
        private ReservationBlock(BlockBehaviour.Properties properties) { super(properties); }
        @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new ReservationBlockEntity(pos, state); }
        @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
        @Override protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return Shapes.empty(); }
    }

    public static final class ReservationBlockEntity extends BlockEntity {
        private int version = 1;
        private UUID token = new UUID(0, 0), receipt = new UUID(0, 0);
        private int index = -1;
        private Role role = Role.SOURCE;
        private ReservationBlockEntity(BlockPos pos, BlockState state) { super(MARKER_ENTITY.get(), pos, state); }
        @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putInt("format", version); tag.putUUID("token", token); tag.putUUID("receipt", receipt);
            tag.putInt("cell", index); tag.putString("role", role.name());
        }
        @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            version = tag.getInt("format");
            token = tag.hasUUID("token") ? tag.getUUID("token") : new UUID(0, 0);
            receipt = tag.hasUUID("receipt") ? tag.getUUID("receipt") : new UUID(0, 0);
            index = tag.getInt("cell");
            try { role = Role.valueOf(tag.getString("role")); }
            catch (IllegalArgumentException ex) { version = -1; role = Role.SOURCE; }
        }
    }
}
