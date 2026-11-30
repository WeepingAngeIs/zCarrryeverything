package dev.anya.carryeverything.block;

import dev.anya.carryeverything.CarryEverything;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/** Optional OPAC public API, verified against 1.21 source 937cfb4083fcd79302fbe58f5da0c6a449bb4c41. */
public final class OpacAdapter implements ClaimProtection.Adapter {
    private static final AtomicBoolean ATTEMPTED = new AtomicBoolean();
    private static volatile OpacAdapter registered;
    private final AtomicBoolean failureLogged = new AtomicBoolean();
    private final Method getApi, getProtection, getManager, getClaim, getOwner;
    private final Method hasAccess, blockInteraction, blockPlacement, entityInteraction;
    private final Method getPlayerData, adminMode, moderatorMode;

    private OpacAdapter() throws ReflectiveOperationException {
        Class<?> api = Class.forName("xaero.pac.common.server.api.OpenPACServerAPI");
        Class<?> protection = Class.forName("xaero.pac.common.server.claims.protection.api.IChunkProtectionAPI");
        Class<?> manager = Class.forName("xaero.pac.common.server.claims.api.IServerClaimsManagerAPI");
        Class<?> claim = Class.forName("xaero.pac.common.claims.player.api.IPlayerChunkClaimAPI");
        Class<?> playerData = Class.forName("xaero.pac.common.server.player.data.api.ServerPlayerDataAPI");
        getApi = api.getMethod("get", MinecraftServer.class);
        getProtection = api.getMethod("getChunkProtection");
        getManager = api.getMethod("getServerClaimsManager");
        getClaim = manager.getMethod("get", ResourceLocation.class, BlockPos.class);
        getOwner = claim.getMethod("getPlayerId");
        hasAccess = protection.getMethod("hasChunkAccess", Entity.class, ResourceLocation.class, int.class, int.class);
        blockInteraction = protection.getMethod("onBlockInteraction", Entity.class, InteractionHand.class,
                ItemStack.class, ServerLevel.class, BlockPos.class, Direction.class, boolean.class, boolean.class, boolean.class);
        blockPlacement = protection.getMethod("onEntityPlaceBlock", Entity.class, ServerLevel.class, BlockPos.class);
        entityInteraction = protection.getMethod("onEntityInteraction", Entity.class, Entity.class, Entity.class,
                ItemStack.class, InteractionHand.class, boolean.class, boolean.class, boolean.class);
        getPlayerData = playerData.getMethod("from", ServerPlayer.class);
        adminMode = playerData.getMethod("isClaimsAdminMode");
        moderatorMode = playerData.getMethod("isClaimsModeratorMode");
    }

    public static void tryRegister() {
        if (!ModList.get().isLoaded("openpartiesandclaims") || !ATTEMPTED.compareAndSet(false, true)) return;
        try {
            OpacAdapter adapter = new OpacAdapter();
            ClaimProtection.registerAdapter("openpartiesandclaims", adapter);
            registered = adapter;
            CarryEverything.LOGGER.info("Carry Everything registered the optional Open Parties and Claims public API adapter");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            CarryEverything.LOGGER.error("OPAC API is incompatible; carry remains blocked for this provider", error);
        }
    }

    private Object api(MinecraftServer server) throws ReflectiveOperationException {
        return getApi.invoke(null, server);
    }
    private Object protection(MinecraftServer server) throws ReflectiveOperationException {
        return getProtection.invoke(api(server));
    }
    private boolean access(Object protection, Entity actor, ServerLevel level, BlockPos pos)
            throws ReflectiveOperationException {
        return Boolean.TRUE.equals(hasAccess.invoke(protection, actor, level.dimension().location(), pos.getX() >> 4, pos.getZ() >> 4));
    }
    private void failed(Throwable error) {
        if (failureLogged.compareAndSet(false, true))
            CarryEverything.LOGGER.error("OPAC could not verify carry permission; refusing the operation", error);
    }

    @Override
    public boolean mayMove(ServerPlayer actor, ServerLevel level, BlockPos pos, CarryBlockPermissionEvent.Operation operation) {
        if (!level.hasChunkAt(pos)) return false;
        try {
            Object protection = protection(level.getServer());
            // Carrying moves ownership-bearing contents, so an interaction-only public
            // container exception is insufficient. Require actual full chunk access too.
            if (!access(protection, actor, level, pos)) return false;
            if (operation == CarryBlockPermissionEvent.Operation.ENTITY_INTERACT) return false;
            if (operation == CarryBlockPermissionEvent.Operation.PLACE)
                return Boolean.FALSE.equals(blockPlacement.invoke(protection, actor, level, pos));
            if (actor.level() != level) return false;
            return Boolean.FALSE.equals(blockInteraction.invoke(protection, actor, InteractionHand.MAIN_HAND,
                    actor.getMainHandItem(), level, pos, Direction.UP, true, false, true))
                    && Boolean.FALSE.equals(blockInteraction.invoke(protection, actor, InteractionHand.MAIN_HAND,
                    actor.getMainHandItem(), level, pos, Direction.UP, false, false, true));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            failed(error); return false;
        }
    }

    @Override
    public boolean mayInteractEntity(ServerPlayer actor, ServerLevel level, BlockPos pos, Entity target) {
        try {
            Object protection = protection(level.getServer());
            if (!level.hasChunkAt(pos) || !access(protection, actor, level, pos)) return false;
            // Travel has a dedicated query for the actual traveler at both endpoints.
            // A targetless interaction must not silently approve a carrier's passengers.
            if (target == null) return false;
            if (target.level() != level || actor.level() != level) return false;
            return Boolean.FALSE.equals(entityInteraction.invoke(protection, actor, actor, target,
                    actor.getMainHandItem(), InteractionHand.MAIN_HAND, false, false, true));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            failed(error); return false;
        }
    }

    @Override
    public boolean mayTravel(Entity traveler, ServerLevel source, BlockPos sourcePosition,
                             ServerLevel destination, BlockPos destinationPosition) {
        if (traveler.level() != source || !traveler.isAlive() || source.getServer() != destination.getServer()
                || !sourcePosition.equals(traveler.blockPosition()) || !source.hasChunkAt(sourcePosition)
                || !destination.hasChunkAt(destinationPosition)) return false;
        try {
            Object protection = protection(source.getServer());
            // OPAC's portal policy is invoked from handlePortal, not the loader's
            // changeDimension event. Every carried traveler therefore needs a source
            // check too. Full access is a conservative sufficient condition for that
            // policy. Use the traveler, never the root player's permissions for a mob.
            return access(protection, traveler, source, sourcePosition)
                    && access(protection, traveler, destination, destinationPosition);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            failed(error); return false;
        }
    }

    @Override
    public boolean containsAuthorizedClaim(ServerPlayer actor, ServerLevel level, BlockPos pos) {
        ClaimSnapshot snapshot = inspectClaim(actor, level, pos);
        return snapshot.ready() && snapshot.claimed() && snapshot.fullAccess()
                && mayMove(actor, level, pos, CarryBlockPermissionEvent.Operation.PICKUP)
                && mayMove(actor, level, pos, CarryBlockPermissionEvent.Operation.PLACE);
    }

    /** Read-only diagnostics; never toggles OPAC administrator or moderator modes. */
    public record ClaimSnapshot(boolean ready, boolean claimed, UUID owner, boolean fullAccess,
                                boolean adminMode, boolean moderatorMode) { }
    public static ClaimSnapshot inspectClaim(ServerPlayer actor, ServerLevel level, BlockPos pos) {
        OpacAdapter adapter = registered;
        if (adapter == null || !level.hasChunkAt(pos)) return new ClaimSnapshot(false, false, null, false, false, false);
        try {
            Object api = adapter.api(level.getServer());
            Object claim = adapter.getClaim.invoke(adapter.getManager.invoke(api), level.dimension().location(), pos);
            Object playerData = adapter.getPlayerData.invoke(null, actor);
            return new ClaimSnapshot(true, claim != null, claim == null ? null : (UUID) adapter.getOwner.invoke(claim),
                    adapter.access(adapter.getProtection.invoke(api), actor, level, pos),
                    Boolean.TRUE.equals(adapter.adminMode.invoke(playerData)),
                    Boolean.TRUE.equals(adapter.moderatorMode.invoke(playerData)));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            adapter.failed(error);
            return new ClaimSnapshot(false, false, null, false, false, false);
        }
    }
}
