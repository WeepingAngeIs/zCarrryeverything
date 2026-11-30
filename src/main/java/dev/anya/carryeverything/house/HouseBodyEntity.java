package dev.anya.carryeverything.house;

import dev.anya.carryeverything.block.AssemblyCustodyService.BodyView;
import dev.anya.carryeverything.block.AssemblyCustodyService.HouseBlock;
import dev.anya.carryeverything.house.network.HouseNetwork;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A state-only collision/render view of journal-owned custody. It cannot place
 * blocks, expose inventories, tick block entities, or authorize a transaction.
 */
public final class HouseBodyEntity extends Entity {
    public static final int MAX_VIEW_BLOCKS = 64;
    public static final int MAX_VIEW_AXIS = 16;
    private static final EntityDataAccessor<CompoundTag> VIEW = SynchedEntityData.defineId(HouseBodyEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Boolean> FROZEN = SynchedEntityData.defineId(HouseBodyEntity.class, EntityDataSerializers.BOOLEAN);
    private UUID token;
    private UUID owner;
    private BlockPos size = BlockPos.ZERO;
    private List<HouseBlock> cells = List.of();
    private List<VoxelShape> relativeShapes = List.of();
    private List<VoxelShape> worldShapes = List.of();
    private long revision;
    private boolean loadedFromDisk;
    private boolean receivedFrame;

    public HouseBodyEntity(EntityType<? extends HouseBodyEntity> type, Level level) {
        super(type, level);
        noPhysics = true; // The view is moved only by validated plans. Occupants retain normal collision.
        // The dormant interior rejects ordinary new world blocks/spawns. This is
        // only a placement obstruction; movement uses the precise per-cell shapes.
        blocksBuilding = true;
        setNoGravity(true);
    }

    public void initialize(BodyView view) {
        if (!view.dimension().equals(level().dimension())) throw new IllegalArgumentException("House view dimension differs from its level");
        validate(view.token(), view.owner(), view.size(), view.cells());
        token = view.token(); owner = view.owner(); size = view.size().immutable();
        cells = view.cells().stream().map(cell -> new HouseBlock(cell.offset().immutable(), cell.state())).toList();
        relativeShapes = HouseCollisions.relativeShapes(level(), cells);
        setPos(view.origin());
        entityData.set(VIEW, writeView());
        entityData.set(FROZEN, true);
        loadedFromDisk = false; // initialize is called only after the journal has supplied its verified view.
        HouseTransport.initialize(this);
    }

    private static void validate(UUID token, UUID owner, BlockPos size, List<HouseBlock> cells) {
        if (token == null || owner == null || cells.isEmpty() || cells.size() > MAX_VIEW_BLOCKS
                || size.getX() < 1 || size.getY() < 1 || size.getZ() < 1
                || size.getX() > MAX_VIEW_AXIS || size.getY() > MAX_VIEW_AXIS || size.getZ() > MAX_VIEW_AXIS)
            throw new IllegalArgumentException("House view exceeds the bounded prototype");
        Set<BlockPos> seen = new HashSet<>();
        for (HouseBlock cell : cells) {
            BlockPos p = cell.offset();
            if (!seen.add(p) || p.getX() < 0 || p.getY() < 0 || p.getZ() < 0
                    || p.getX() >= size.getX() || p.getY() >= size.getY() || p.getZ() >= size.getZ()
                    || cell.state().isAir() || !cell.state().getFluidState().isEmpty() || !canRenderState(cell.state()))
                throw new IllegalArgumentException("Invalid house view cell");
        }
    }

    public static boolean canRenderState(BlockState state) {
        return state.getRenderShape() == RenderShape.MODEL
                || state.getRenderShape() == RenderShape.ENTITYBLOCK_ANIMATED
                && (state.getBlock() instanceof ChestBlock || state.getBlock() instanceof ShulkerBoxBlock);
    }

    public UUID token() { return token; }
    public UUID owner() { return owner; }
    public BlockPos size() { return size; }
    public List<HouseBlock> cells() { return cells; }
    public List<VoxelShape> relativeShapes() { return relativeShapes; }
    public List<VoxelShape> worldShapes() { return worldShapes; }
    public long revision() { return revision; }
    public boolean initialized() { return token != null && !cells.isEmpty(); }
    public boolean loadedFromDisk() { return loadedFromDisk; }
    public boolean frozen() { return entityData.get(FROZEN); }
    public void setFrozen(boolean frozen) {
        boolean changed = frozen() != frozen;
        entityData.set(FROZEN, frozen);
        if (changed && !level().isClientSide && initialized()) HouseNetwork.sendPose(this);
    }
    public HouseTransport.MovePlan planTranslation(Vec3 delta, Predicate<ServerPlayer> participation) {
        return HouseTransport.plan(this, delta, participation);
    }
    /** Non-destructive capture preflight only. Commit rejects every plan carrying a source mask. */
    public HouseTransport.MovePlan planCaptureTranslation(Vec3 delta, Predicate<ServerPlayer> participation, Set<BlockPos> sourceCells) {
        return HouseTransport.planCapture(this, delta, participation, sourceCells);
    }
    public boolean commitTranslation(HouseTransport.MovePlan plan) { return HouseTransport.commit(this, plan); }

    void advance(Vec3 origin) {
        revision++;
        setPos(origin);
    }

    public void acceptClientFrame(Vec3 origin, long revision, boolean frozen) {
        if (!level().isClientSide || revision < this.revision || !finite(origin)) return;
        receivedFrame = true;
        this.revision = revision;
        entityData.set(FROZEN, frozen);
        setPos(origin);
    }

    @Override public void setPos(double x, double y, double z) {
        super.setPos(x, y, z);
        refreshBounds();
    }

    private void refreshBounds() {
        if (size == null || cells == null || cells.isEmpty()) return;
        setBoundingBox(new AABB(getX(), getY(), getZ(), getX() + size.getX(), getY() + size.getY(), getZ() + size.getZ()));
        worldShapes = relativeShapes.stream().map(shape -> shape.move(getX(), getY(), getZ())).toList();
    }

    @Override public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        // Discrete authoritative origins drive collisions. Render interpolation
        // must never introduce a fractional, unacknowledged movement frame.
        if (!receivedFrame) setPos(x, y, z);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(VIEW, new CompoundTag());
        builder.define(FROZEN, true);
    }
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> accessor) {
        super.onSyncedDataUpdated(accessor);
        if (level().isClientSide && VIEW.equals(accessor)) readView(entityData.get(VIEW));
    }

    private CompoundTag writeView() {
        CompoundTag data = new CompoundTag();
        data.putUUID("Token", token); data.putUUID("Owner", owner);
        data.putInt("SizeX", size.getX()); data.putInt("SizeY", size.getY()); data.putInt("SizeZ", size.getZ());
        ListTag list = new ListTag();
        for (HouseBlock cell : cells) {
            CompoundTag item = new CompoundTag();
            item.putInt("X", cell.offset().getX()); item.putInt("Y", cell.offset().getY()); item.putInt("Z", cell.offset().getZ());
            item.put("State", NbtUtils.writeBlockState(cell.state()));
            list.add(item);
        }
        data.put("Cells", list);
        return data;
    }

    private void readView(CompoundTag data) {
        if (!data.hasUUID("Token") || !data.hasUUID("Owner")) return;
        try {
            ListTag list = data.getList("Cells", Tag.TAG_COMPOUND);
            if (list.size() > MAX_VIEW_BLOCKS) throw new IllegalArgumentException("Oversized body view");
            List<HouseBlock> decoded = new ArrayList<>();
            for (int i = 0; i < list.size(); i++) {
                CompoundTag item = list.getCompound(i);
                decoded.add(new HouseBlock(new BlockPos(item.getInt("X"), item.getInt("Y"), item.getInt("Z")),
                        NbtUtils.readBlockState(level().registryAccess().lookupOrThrow(Registries.BLOCK), item.getCompound("State"))));
            }
            BlockPos decodedSize = new BlockPos(data.getInt("SizeX"), data.getInt("SizeY"), data.getInt("SizeZ"));
            validate(data.getUUID("Token"), data.getUUID("Owner"), decodedSize, decoded);
            token = data.getUUID("Token"); owner = data.getUUID("Owner"); size = decodedSize;
            cells = List.copyOf(decoded);
            relativeShapes = HouseCollisions.relativeShapes(level(), cells);
            refreshBounds();
        } catch (RuntimeException failure) {
            cells = List.of(); relativeShapes = List.of(); worldShapes = List.of();
            entityData.set(FROZEN, true);
        }
    }

    @Override protected void readAdditionalSaveData(CompoundTag data) {
        loadedFromDisk = true;
        // This contains only ordinary states/offsets, never custody or block-entity NBT.
        readView(data.getCompound("View"));
        revision = Math.max(0, data.getLong("Revision"));
        if (initialized()) entityData.set(VIEW, writeView());
        entityData.set(FROZEN, true);
        HouseTransport.initialize(this);
    }
    @Override protected void addAdditionalSaveData(CompoundTag data) {
        if (initialized()) data.put("View", writeView());
        data.putLong("Revision", revision);
    }
    @Override public void tick() {
        super.tick();
        setDeltaMovement(Vec3.ZERO);
        if (!level().isClientSide && initialized()) HouseTransport.tick(this);
    }
    @Override public void onAddedToLevel() {
        super.onAddedToLevel();
        HouseCollisions.added(this);
        HouseTransport.initialize(this);
    }
    @Override public void onRemovedFromLevel() {
        HouseCollisions.removed(this);
        HouseTransport.removed(this);
        super.onRemovedFromLevel();
    }
    @Override public void remove(RemovalReason reason) {
        HouseTransport.removed(this);
        super.remove(reason);
    }
    @Override public boolean isPickable() { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean canBeCollidedWith() { return false; }
    @Override protected boolean canAddPassenger(Entity rider) { return false; }
    @Override public Entity changeDimension(DimensionTransition transition) { return null; }
    @Override public boolean teleportTo(ServerLevel destination, double x, double y, double z, Set<RelativeMovement> relative, float yaw, float pitch) {
        // A view has no independent transport authority. The controller uses validated translations.
        return false;
    }
    public static boolean finite(Vec3 point) { return Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z); }
}
