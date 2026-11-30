package dev.anya.carryeverything.compat;

import com.mojang.logging.LogUtils;
import dev.anya.carryeverything.CarryInteractions;
import dev.anya.carryeverything.block.BlockCarryService;
import dev.anya.carryeverything.block.AssemblyCustodyService;
import dev.anya.carryeverything.house.HouseBodyEntity;
import dev.anya.carryeverything.house.HouseController;
import dev.anya.carryeverything.carry.CarryManager;
import dev.anya.carryeverything.carry.CarrySeatEntity;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.slf4j.Logger;

/**
 * Optional mutual exclusion with Carry On's 1.21.1 public event and data API.
 * Only common/server classes are reflected; no upstream code or dependency is bundled.
 */
public final class CarryOnCompat {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String UNVERIFIED = "Carry On coexistence could not be verified. Put down existing cargo and use only one carrying mod until its compatibility adapter is updated.";
    private enum Status { NEW, ABSENT, READY, UNSUPPORTED }
    private record State(boolean carrying, boolean keyPressed) {}
    private static Status status = Status.NEW;
    private static Method getCarryData, isCarrying, isKeyPressed;
    private static Field pickupPlayer, pickupTarget;
    private static final Map<UUID, Long> LAST_MESSAGE = new HashMap<>();

    private CarryOnCompat() {}

    /** Call once during common setup, before gameplay events are posted. */
    public static synchronized void register(IEventBus bus) {
        if (status != Status.NEW) return;
        if (!ModList.get().isLoaded("carryon")) { status = Status.ABSENT; return; }
        // These two listeners protect stacking, for which upstream provides no custom event.
        // They listen only to interactions, never the base Event type or every game event.
        bus.addListener(EventPriority.HIGHEST, false, PlayerInteractEvent.EntityInteract.class, CarryOnCompat::entityInteraction);
        bus.addListener(EventPriority.HIGHEST, false, PlayerInteractEvent.RightClickBlock.class, CarryOnCompat::blockInteraction);
        try {
            ClassLoader loader = CarryOnCompat.class.getClassLoader();
            Class<?> manager = Class.forName("tschipp.carryon.common.carry.CarryOnDataManager", false, loader);
            Class<?> data = Class.forName("tschipp.carryon.common.carry.CarryOnData", false, loader);
            getCarryData = manager.getMethod("getCarryData", Player.class);
            isCarrying = data.getMethod("isCarrying");
            isKeyPressed = data.getMethod("isKeyPressed");
            if (!data.isAssignableFrom(getCarryData.getReturnType()) || isCarrying.getReturnType() != boolean.class
                    || isKeyPressed.getReturnType() != boolean.class) throw new ReflectiveOperationException("Unsupported Carry On data signature");
            Class<? extends Event> event = Class.forName("tschipp.carryon.events.EntityPickupEvent", false, loader).asSubclass(Event.class);
            if (!ICancellableEvent.class.isAssignableFrom(event)) throw new ReflectiveOperationException("Carry On pickup event is not cancellable");
            pickupPlayer = event.getField("player");
            pickupTarget = event.getField("target");
            if (!Player.class.isAssignableFrom(pickupPlayer.getType()) || !Entity.class.isAssignableFrom(pickupTarget.getType()))
                throw new ReflectiveOperationException("Unsupported Carry On pickup event fields");
            registerPickup(bus, event);
            status = Status.READY;
            LOGGER.info("Carry Everything registered the optional Carry On 1.21.1 mutual-exclusion adapter");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            failClosed(failure);
        }
    }

    private static <T extends Event> void registerPickup(IEventBus bus, Class<T> eventType) {
        bus.addListener(EventPriority.HIGHEST, false, eventType, CarryOnCompat::pickup);
    }

    /** Null means the two live actors have no conflicting Carry On cargo. */
    public static String denial(LivingEntity actor, LivingEntity target) {
        if (!ModList.get().isLoaded("carryon")) return null;
        if (status != Status.READY) return UNVERIFIED;
        if (actor instanceof Player player) {
            State state = read(player);
            if (state == null) return UNVERIFIED;
            if (state.carrying()) return "Put away the Carry Everything glove and place your Carry On cargo first.";
        }
        if (target instanceof Player player && target != actor) {
            State state = read(player);
            if (state == null) return UNVERIFIED;
            if (state.carrying()) return "That player must place their Carry On cargo before joining a Carry Everything tree.";
        }
        return null;
    }

    public static String statusText() {
        return switch (status) {
            case ABSENT -> "Carry On is not installed.";
            case READY -> "Carry On adapter is active; the two carry systems use separate cargo.";
            case NEW, UNSUPPORTED -> UNVERIFIED;
        };
    }

    private static State read(Player player) {
        if (status != Status.READY) return null;
        try {
            Object data = getCarryData.invoke(null, player);
            if (data == null) throw new ReflectiveOperationException("Carry On returned no carry data");
            return new State((boolean) isCarrying.invoke(data), (boolean) isKeyPressed.invoke(data));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            failClosed(failure);
            return null;
        }
    }

    private static synchronized void failClosed(Throwable failure) {
        if (status != Status.UNSUPPORTED) LOGGER.warn(UNVERIFIED, failure);
        status = Status.UNSUPPORTED;
    }

    private static boolean ours(Entity entity) {
        if (!(entity.level() instanceof ServerLevel level)) return false;
        CarryManager manager = CarryManager.get(level.getServer());
        Entity current = entity;
        for (int depth = 0; current != null && depth <= 101; depth++, current = current.getVehicle()) {
            if (current instanceof CarrySeatEntity || current instanceof HouseBodyEntity || current.getTags().contains("carryeverything_ephemeral_display")
                    || manager.isCarried(current) || manager.hasChildren(current)
                    || current instanceof ServerPlayer player && (BlockCarryService.hasBlock(player)
                    || AssemblyCustodyService.hasCustody(player)||HouseController.isInsideHouse(player))) return true;
        }
        return false;
    }

    private static void pickup(Event event) {
        if (!(event instanceof ICancellableEvent cancellable)) return;
        ServerPlayer actor = null;
        try {
            Object actorValue = pickupPlayer.get(event), targetValue = pickupTarget.get(event);
            if (!(actorValue instanceof ServerPlayer player) || !(targetValue instanceof Entity target))
                throw new ReflectiveOperationException("Carry On supplied an unexpected pickup event");
            actor = player;
            if (ours(player) || ours(target)) {
                cancellable.setCanceled(true);
                message(player, status == Status.READY ? "Finish the Carry Everything carry before using Carry On on these entities." : UNVERIFIED);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            cancellable.setCanceled(true);
            failClosed(failure);
            if (actor != null) message(actor, UNVERIFIED);
        }
    }

    private static void entityInteraction(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        State state = read(player);
        boolean involved = ours(player) || ours(event.getTarget());
        boolean glove = CarryInteractions.glove(player);
        boolean pickupIntent = player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty()
                && state != null && state.keyPressed();
        if (state == null && (involved || glove)
                || state != null && state.carrying() && (involved || glove)
                || involved && pickupIntent) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
            message(player, state == null ? UNVERIFIED : state.carrying()
                    ? "Put away the Carry Everything glove and place Carry On cargo on the ground first."
                    : "This entity belongs to a Carry Everything tree. Use its glove or drop that tree first.");
        }
    }

    private static void blockInteraction(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        State state = read(player);
        boolean involved = ours(player), glove = CarryInteractions.glove(player);
        boolean pickupIntent = player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty()
                && state != null && state.keyPressed() && !state.carrying();
        // Existing Carry On cargo can still be safely placed with the glove put away.
        if (state == null && (involved || glove) || state != null && state.carrying() && glove
                || involved && pickupIntent) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
            message(player, state == null ? UNVERIFIED : state.carrying()
                    ? "Put away the Carry Everything glove and place your Carry On cargo first."
                    : "Finish the Carry Everything carry before picking up a block with Carry On.");
        }
    }

    private static void message(ServerPlayer player, String text) {
        long tick = player.server.getTickCount();
        Long previous = LAST_MESSAGE.get(player.getUUID());
        if (previous != null && tick >= previous && tick - previous < 40) return;
        LAST_MESSAGE.put(player.getUUID(), tick);
        if (LAST_MESSAGE.size() > 256) LAST_MESSAGE.entrySet().removeIf(e -> tick - e.getValue() > 1200 || tick < e.getValue());
        player.displayClientMessage(Component.literal(text), true);
    }
}
