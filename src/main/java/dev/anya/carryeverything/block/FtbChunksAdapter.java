package dev.anya.carryeverything.block;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;

/**
 * Optional public-API bridge, based on FTB Chunks 1.21.1 API at
 * 1d40219adef434233f976bc9f71f53d549aad9eb. No dependency is bundled,
 * no private members are accessed, and no FTB setting/bypass/team state is changed.
 */
public final class FtbChunksAdapter implements ClaimProtection.Adapter {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final AtomicBoolean ATTEMPTED = new AtomicBoolean();
    private static volatile FtbChunksAdapter registered;
    private final AtomicBoolean failureLogged = new AtomicBoolean();
    private final Method api;
    private final Method isManagerLoaded;
    private final Method getManager;
    private final Method shouldPreventInteraction;
    private final Constructor<?> chunkPosition;
    private final Method getChunk;
    private final Method getTeamData;
    private final Method getTeam;
    private final Method getTeamId;
    private final Method getOwner;
    private final Method isTeamMember;
    private final Method isAlly;
    private final Method getBypassProtection;
    private final Object editBlock;
    private final Object interactBlock;
    private final Object interactEntity;

    private FtbChunksAdapter() throws ReflectiveOperationException {
        Class<?> apiEntry = Class.forName("dev.ftb.mods.ftbchunks.api.FTBChunksAPI");
        Class<?> apiType = Class.forName("dev.ftb.mods.ftbchunks.api.FTBChunksAPI$API");
        Class<?> manager = Class.forName("dev.ftb.mods.ftbchunks.api.ClaimedChunkManager");
        Class<?> protection = Class.forName("dev.ftb.mods.ftbchunks.api.Protection");
        Class<?> chunkDimPos = Class.forName("dev.ftb.mods.ftblibrary.math.ChunkDimPos");
        Class<?> claimedChunk = Class.forName("dev.ftb.mods.ftbchunks.api.ClaimedChunk");
        Class<?> teamData = Class.forName("dev.ftb.mods.ftbchunks.api.ChunkTeamData");
        Class<?> team = Class.forName("dev.ftb.mods.ftbteams.api.Team");
        api = apiEntry.getMethod("api");
        isManagerLoaded = apiType.getMethod("isManagerLoaded");
        getManager = apiType.getMethod("getManager");
        shouldPreventInteraction = manager.getMethod("shouldPreventInteraction", Entity.class,
                InteractionHand.class, BlockPos.class, protection, Entity.class);
        chunkPosition = chunkDimPos.getConstructor(Level.class, BlockPos.class);
        getChunk = manager.getMethod("getChunk", chunkDimPos);
        getTeamData = claimedChunk.getMethod("getTeamData");
        getTeam = teamData.getMethod("getTeam");
        getTeamId = team.getMethod("getId");
        getOwner = team.getMethod("getOwner");
        isTeamMember = teamData.getMethod("isTeamMember", UUID.class);
        isAlly = teamData.getMethod("isAlly", UUID.class);
        getBypassProtection = manager.getMethod("getBypassProtection", UUID.class);
        editBlock = protection.getField("EDIT_BLOCK").get(null);
        interactBlock = protection.getField("INTERACT_BLOCK").get(null);
        interactEntity = protection.getField("INTERACT_ENTITY").get(null);
    }

    /** Call from common setup (enqueueWork); a loaded incompatible provider remains blocked. */
    public static void tryRegister() {
        if (!ModList.get().isLoaded("ftbchunks") || !ATTEMPTED.compareAndSet(false, true)) return;
        try {
            FtbChunksAdapter adapter = new FtbChunksAdapter();
            ClaimProtection.registerAdapter("ftbchunks", adapter);
            registered = adapter;
            LOGGER.info("Carry Everything registered the optional FTB Chunks public API protection adapter");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            LOGGER.error("FTB Chunks API could not be bound; carry actions stay blocked by the claim-provider safety gate", ex);
        }
    }

    @Override
    public boolean mayMove(ServerPlayer actor, ServerLevel level, BlockPos position,
                           CarryBlockPermissionEvent.Operation operation) {
        if (operation == CarryBlockPermissionEvent.Operation.ENTITY_INTERACT)
            return mayInteractEntity(actor, level, position, null);
        // Pickup/removal and placement are block edits. Right-click carries also require
        // ordinary interaction rights; FTB evaluates the real claim/team/privacy policy.
        return permitted(actor, level, position, editBlock, null)
                && permitted(actor, level, position, interactBlock, null);
    }

    @Override
    public boolean mayInteractEntity(ServerPlayer actor, ServerLevel level, BlockPos position, Entity target) {
        return permitted(actor, level, position, interactEntity, target);
    }

    @Override
    public boolean containsAuthorizedClaim(ServerPlayer actor, ServerLevel level, BlockPos position) {
        if (actor.level() != level || !actor.isAlive() || actor.isSpectator() || !level.hasChunkAt(position)) return false;
        try {
            Object manager = readyManager();
            return manager != null && getChunk.invoke(manager, chunkPosition.newInstance(level, position)) != null
                    && allowed(manager, actor, position, editBlock, null)
                    && allowed(manager, actor, position, interactBlock, null);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            logFailure(ex);
            return false;
        }
    }

    /**
     * Read-only server diagnostics for hosted claim tests. This is not a move permission;
     * all other protection providers and ordinary interaction events must still permit it.
     * Null IDs mean there is no claimed team or the provider could not be queried.
     */
    public record ClaimSnapshot(boolean ready, boolean claimed, UUID teamId, UUID ownerId,
                                boolean actorMember, boolean actorAlly, boolean blockEditAllowed,
                                boolean blockInteractAllowed, boolean bypassProtection) {
        private static ClaimSnapshot unavailable() {
            return new ClaimSnapshot(false, false, null, null, false, false, false, false, false);
        }
    }

    public static ClaimSnapshot inspectClaim(ServerPlayer actor, ServerLevel level, BlockPos position) {
        FtbChunksAdapter adapter = registered;
        if (adapter == null || actor.level() != level) return ClaimSnapshot.unavailable();
        return adapter.snapshot(actor, level, position);
    }

    private ClaimSnapshot snapshot(ServerPlayer actor, ServerLevel level, BlockPos position) {
        try {
            Object manager = readyManager();
            if (manager == null) return ClaimSnapshot.unavailable();
            Object chunk = getChunk.invoke(manager, chunkPosition.newInstance(level, position));
            Object data = chunk == null ? null : getTeamData.invoke(chunk);
            Object team = data == null ? null : getTeam.invoke(data);
            UUID teamId = team == null ? null : (UUID) getTeamId.invoke(team);
            UUID ownerId = team == null ? null : (UUID) getOwner.invoke(team);
            if (chunk != null && (teamId == null || ownerId == null)) return ClaimSnapshot.unavailable();
            return new ClaimSnapshot(true, chunk != null, teamId, ownerId,
                    data != null && Boolean.TRUE.equals(isTeamMember.invoke(data, actor.getUUID())),
                    data != null && Boolean.TRUE.equals(isAlly.invoke(data, actor.getUUID())),
                    allowed(manager, actor, position, editBlock, null),
                    allowed(manager, actor, position, interactBlock, null),
                    Boolean.TRUE.equals(getBypassProtection.invoke(manager, actor.getUUID())));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            logFailure(ex);
            return ClaimSnapshot.unavailable();
        }
    }

    private Object readyManager() throws ReflectiveOperationException {
        Object instance = api.invoke(null);
        return Boolean.TRUE.equals(isManagerLoaded.invoke(instance)) ? getManager.invoke(instance) : null;
    }

    private boolean allowed(Object manager, ServerPlayer actor, BlockPos position, Object protection, Entity target)
            throws ReflectiveOperationException {
        Object denied = shouldPreventInteraction.invoke(manager, actor, InteractionHand.MAIN_HAND, position, protection, target);
        if (!(denied instanceof Boolean prevented)) throw new IllegalStateException("Unexpected FTB protection response");
        return !prevented;
    }

    private boolean permitted(ServerPlayer actor, ServerLevel level, BlockPos position, Object protection, Entity target) {
        // FTB's API derives dimension from actor.level(); it must never be used to approve
        // a different dimension by merely supplying coordinates from that dimension.
        if (actor.level() != level || !actor.isAlive() || actor.isSpectator()) return false;
        try {
            Object manager = readyManager();
            return manager != null && allowed(manager, actor, position, protection, target);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            logFailure(ex);
            return false;
        }
    }

    private void logFailure(Throwable failure) {
        if (failureLogged.compareAndSet(false, true)) {
            Throwable cause = failure instanceof InvocationTargetException invocation && invocation.getCause() != null
                    ? invocation.getCause() : failure;
            LOGGER.error("FTB Chunks could not verify a carry action; denying it", cause);
        }
    }
}
