package dev.anya.carryeverything.block;

import com.mojang.logging.LogUtils;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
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
    private final AtomicBoolean failureLogged = new AtomicBoolean();
    private final Method api;
    private final Method isManagerLoaded;
    private final Method getManager;
    private final Method shouldPreventInteraction;
    private final Object editBlock;
    private final Object interactBlock;
    private final Object interactEntity;

    private FtbChunksAdapter() throws ReflectiveOperationException {
        Class<?> apiEntry = Class.forName("dev.ftb.mods.ftbchunks.api.FTBChunksAPI");
        Class<?> apiType = Class.forName("dev.ftb.mods.ftbchunks.api.FTBChunksAPI$API");
        Class<?> manager = Class.forName("dev.ftb.mods.ftbchunks.api.ClaimedChunkManager");
        Class<?> protection = Class.forName("dev.ftb.mods.ftbchunks.api.Protection");
        api = apiEntry.getMethod("api");
        isManagerLoaded = apiType.getMethod("isManagerLoaded");
        getManager = apiType.getMethod("getManager");
        shouldPreventInteraction = manager.getMethod("shouldPreventInteraction", Entity.class,
                InteractionHand.class, BlockPos.class, protection, Entity.class);
        editBlock = protection.getField("EDIT_BLOCK").get(null);
        interactBlock = protection.getField("INTERACT_BLOCK").get(null);
        interactEntity = protection.getField("INTERACT_ENTITY").get(null);
    }

    /** Call from common setup (enqueueWork); a loaded incompatible provider remains blocked. */
    public static void tryRegister() {
        if (!ModList.get().isLoaded("ftbchunks") || !ATTEMPTED.compareAndSet(false, true)) return;
        try {
            ClaimProtection.registerAdapter("ftbchunks", new FtbChunksAdapter());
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

    private boolean permitted(ServerPlayer actor, ServerLevel level, BlockPos position, Object protection, Entity target) {
        // FTB's API derives dimension from actor.level(); it must never be used to approve
        // a different dimension by merely supplying coordinates from that dimension.
        if (actor.level() != level || !actor.isAlive() || actor.isSpectator()) return false;
        try {
            Object instance = api.invoke(null);
            if (!Boolean.TRUE.equals(isManagerLoaded.invoke(instance))) return false;
            Object manager = getManager.invoke(instance);
            Object denied = shouldPreventInteraction.invoke(manager, actor, InteractionHand.MAIN_HAND, position, protection, target);
            return Boolean.FALSE.equals(denied);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            if (failureLogged.compareAndSet(false, true)) {
                Throwable cause = ex instanceof InvocationTargetException invocation && invocation.getCause() != null
                        ? invocation.getCause() : ex;
                LOGGER.error("FTB Chunks could not verify a carry action; denying it", cause);
            }
            return false;
        }
    }
}
