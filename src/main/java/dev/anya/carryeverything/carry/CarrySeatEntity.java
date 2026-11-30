package dev.anya.carryeverything.carry;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Vanilla vehicle mechanics anchor riders without replacing their inventory or controls. */
public final class CarrySeatEntity extends Entity {
    private static final EntityDataAccessor<Integer> CARRIER_ID = SynchedEntityData.defineId(CarrySeatEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SLOT = SynchedEntityData.defineId(CarrySeatEntity.class, EntityDataSerializers.INT);
    private UUID carrierUuid;
    private boolean loadedFromDisk;

    public CarrySeatEntity(EntityType<? extends CarrySeatEntity> type, Level level) {
        super(type, level);
        noPhysics = true; // The invisible anchor has no collision. Riders retain their real collision boxes.
        setNoGravity(true);
        setInvisible(true);
    }

    public void initialize(LivingEntity carrier, SeatSlot slot, Vec3 position) {
        carrierUuid = carrier.getUUID();
        entityData.set(CARRIER_ID, carrier.getId());
        entityData.set(SLOT, slot.ordinal());
        setPos(position);
    }

    public UUID getCarrierUUID() { return carrierUuid; }
    public int getCarrierEntityId() { return entityData.get(CARRIER_ID); }
    public SeatSlot getSlot() { return SeatSlot.fromOrdinal(entityData.get(SLOT)); }
    public void beginRecovery() { loadedFromDisk = true; }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(CARRIER_ID, -1);
        builder.define(SLOT, SeatSlot.HEAD.ordinal());
    }

    @Override protected void readAdditionalSaveData(CompoundTag data) {
        if (data.hasUUID("Carrier")) carrierUuid = data.getUUID("Carrier");
        entityData.set(SLOT, data.getInt("Slot"));
        loadedFromDisk = true;
    }

    @Override protected void addAdditionalSaveData(CompoundTag data) {
        if (carrierUuid != null) data.putUUID("Carrier", carrierUuid);
        data.putInt("Slot", getSlot().ordinal());
    }

    @Override public void tick() {
        super.tick();
        setDeltaMovement(Vec3.ZERO);
        if (level() instanceof ServerLevel level && (loadedFromDisk || carrierUuid == null)) {
            CarryManager.get(level.getServer()).recoverSeat(this);
        }
    }

    @Override protected void positionRider(Entity rider, Entity.MoveFunction move) {
        if (hasPassenger(rider)) {
            move.accept(rider, getX(), getY(), getZ());
            rider.fallDistance = 0;
        }
    }

    @Override public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        if (level() instanceof ServerLevel level)
            return SafeGround.recoveryLocation(level, passenger, position()).orElse(passenger.position());
        return passenger.position();
    }

    @Override public boolean isPickable() { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean canBeCollidedWith() { return false; }
    @Override protected boolean canAddPassenger(Entity rider) { return getPassengers().isEmpty(); }
    @Override public boolean shouldRiderSit() { return getSlot() != SeatSlot.HAND; }

    public void positionPassengerNow(Entity rider) { positionRider(rider, Entity::setPos); }
}
