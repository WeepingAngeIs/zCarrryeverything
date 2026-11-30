package dev.anya.carryeverything.block;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.fml.ModList;

/** Explicit adapters are required for detected claim providers, in addition to vanilla event checks. */
public final class ClaimProtection {
    public static final List<String> KNOWN_CLAIM_MODS = List.of("ftbchunks", "openpartiesandclaims", "flan", "claimchunk", "griefdefender");
    @FunctionalInterface
    public interface Adapter {
        boolean mayMove(ServerPlayer actor, ServerLevel level, BlockPos position,
                        CarryBlockPermissionEvent.Operation operation);
        default boolean mayInteractEntity(ServerPlayer actor, ServerLevel level, BlockPos position, Entity target) {
            return mayMove(actor, level, position, CarryBlockPermissionEvent.Operation.ENTITY_INTERACT);
        }
        /** A positive edit decision in wilderness is not evidence that this position is in a claim. */
        default boolean containsAuthorizedClaim(ServerPlayer actor, ServerLevel level, BlockPos position) {
            return false;
        }
        /** Travel needs the actual traveler and explicit endpoints; carrier rights are not inherited. */
        default boolean mayTravel(Entity traveler, ServerLevel source, BlockPos sourcePosition,
                                  ServerLevel destination, BlockPos destinationPosition) {
            return false;
        }
    }
    private static final Map<String, Adapter> ADAPTERS = new HashMap<>();

    private ClaimProtection() {}

    public static synchronized void registerAdapter(String modId, Adapter adapter) {
        if (modId == null || modId.isBlank() || adapter == null) throw new IllegalArgumentException("Claim adapter is required");
        if (ADAPTERS.putIfAbsent(modId, adapter) != null) throw new IllegalStateException("Claim adapter already registered: " + modId);
    }

    public static String denial(ServerPlayer actor, ServerLevel level, BlockPos position,
                                CarryBlockPermissionEvent.Operation operation, List<String> claimModIds) {
        return denial(actor, level, position, operation, claimModIds, null);
    }

    /**
     * Portal preflight for one actual tree member. Loader dimension-travel events alone
     * do not cover providers that protect only the ordinary handlePortal entry point.
     */
    public static String travelDenial(Entity traveler, ServerLevel destination, BlockPos destinationPosition,
                                      List<String> configuredProviders) {
        if (!(traveler.level() instanceof ServerLevel source) || !traveler.isAlive()
                || source.getServer() != destination.getServer()) return "The traveler or destination could not be verified.";
        BlockPos sourcePosition = traveler.blockPosition();
        if (!source.hasChunkAt(sourcePosition) || !destination.hasChunkAt(destinationPosition))
            return "The travel source and destination must both be loaded.";
        for (String modId : providers(configuredProviders)) {
            if (!ModList.get().isLoaded(modId)) continue;
            Adapter adapter = ADAPTERS.get(modId);
            if (adapter == null) return "Travel needs a verified claim adapter for " + modId + ".";
            try {
                if (!adapter.mayTravel(traveler, source, sourcePosition, destination, destinationPosition))
                    return "The " + modId + " claim adapter cannot authorize this traveler's source and destination.";
            } catch (RuntimeException | LinkageError ex) {
                return "The claim provider could not verify this traveler's source and destination.";
            }
        }
        return null;
    }

    /**
     * Read-only source gate for the later house scanner. At least one loaded, registered
     * provider must positively identify an authorized claim, and every loaded provider
     * must permit both block operations. This does not replace provenance, protected-block
     * validation or the ordinary break/place event checks required by an actual move.
     */
    public static boolean hasAuthorizedClaim(ServerPlayer actor, ServerLevel level, BlockPos position,
                                             List<String> configuredProviders) {
        if (actor.level() != level || !actor.isAlive() || actor.isSpectator()
                || !actor.getAbilities().mayBuild || !level.hasChunkAt(position)
                || !level.mayInteract(actor, position)) return false;
        boolean containsClaim = false;
        for (String modId : providers(configuredProviders)) {
            if (!ModList.get().isLoaded(modId)) continue;
            Adapter adapter = ADAPTERS.get(modId);
            if (adapter == null) return false;
            try {
                if (!adapter.mayMove(actor, level, position, CarryBlockPermissionEvent.Operation.PICKUP)
                        || !adapter.mayMove(actor, level, position, CarryBlockPermissionEvent.Operation.PLACE)) return false;
                containsClaim |= adapter.containsAuthorizedClaim(actor, level, position);
            } catch (RuntimeException | LinkageError ex) {
                return false;
            }
        }
        return containsClaim;
    }

    private static java.util.Set<String> providers(List<String> configuredProviders) {
        java.util.Set<String> providers = new java.util.LinkedHashSet<>(KNOWN_CLAIM_MODS);
        providers.addAll(configuredProviders);
        return providers;
    }

    private static String denial(ServerPlayer actor, ServerLevel level, BlockPos position,
                                 CarryBlockPermissionEvent.Operation operation, List<String> claimModIds, Entity target) {
        for (String modId : providers(claimModIds)) {
            if (!ModList.get().isLoaded(modId)) continue;
            Adapter adapter = ADAPTERS.get(modId);
            if (adapter == null) return "Block carrying is unavailable until a verified claim adapter is installed for " + modId + ".";
            try {
                boolean allowed = operation == CarryBlockPermissionEvent.Operation.ENTITY_INTERACT
                        ? adapter.mayInteractEntity(actor, level, position, target)
                        : adapter.mayMove(actor, level, position, operation);
                if (!allowed) return "The claim does not allow this carry interaction.";
            } catch (RuntimeException | LinkageError ex) {
                return "The claim provider could not verify this block move.";
            }
        }
        return null;
    }

    /** Reusable for entity seats: an unverified claim provider cannot be bypassed by carrying its mobs. */
    public static String entityDenial(ServerPlayer actor, Entity target) {
        return entityDenial(actor, target, KNOWN_CLAIM_MODS);
    }

    public static String entityDenial(ServerPlayer actor, Entity target, List<String> configuredProviders) {
        if (!(target.level() instanceof ServerLevel level) || actor.level() != level
                || !level.mayInteract(actor, target.blockPosition())) return "World protection denies this entity interaction.";
        String atTarget = denial(actor, level, target.blockPosition(), CarryBlockPermissionEvent.Operation.ENTITY_INTERACT, configuredProviders, target);
        if (atTarget != null) return atTarget;
        return denial(actor, level, actor.blockPosition(), CarryBlockPermissionEvent.Operation.ENTITY_INTERACT, configuredProviders, target);
    }
}
