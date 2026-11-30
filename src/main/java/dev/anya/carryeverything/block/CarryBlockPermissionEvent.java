package dev.anya.carryeverything.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

/** Additional permission hook; ordinary interaction/break/place protections are also consulted. */
public final class CarryBlockPermissionEvent extends Event implements ICancellableEvent {
    public enum Operation { PICKUP, PLACE, ENTITY_INTERACT }
    private final ServerPlayer player;
    private final ServerLevel level;
    private final BlockPos pos;
    private final BlockState state;
    private final Operation operation;

    public CarryBlockPermissionEvent(ServerPlayer player, ServerLevel level, BlockPos pos,
                                    BlockState state, Operation operation) {
        this.player = player;
        this.level = level;
        this.pos = pos.immutable();
        this.state = state;
        this.operation = operation;
    }

    public ServerPlayer getPlayer() { return player; }
    public ServerLevel getLevel() { return level; }
    public BlockPos getPos() { return pos; }
    public BlockState getState() { return state; }
    public Operation getOperation() { return operation; }
}
