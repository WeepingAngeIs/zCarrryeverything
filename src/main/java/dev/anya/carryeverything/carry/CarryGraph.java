package dev.anya.carryeverything.carry;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Pure logical forest. All mutation is performed on the Minecraft server thread. */
public final class CarryGraph {
    public record Edge(UUID carrier, UUID rider, SeatSlot slot) {}
    private final Map<UUID, Edge> parents = new HashMap<>();
    private final Map<UUID, EnumMap<SeatSlot, UUID>> children = new HashMap<>();

    public CarryResult mayAttach(UUID carrier, UUID rider, SeatSlot slot, int maxCarried, int maxDepth) {
        if (carrier.equals(rider)) return CarryResult.deny("You cannot carry yourself.");
        if (parents.containsKey(rider)) return CarryResult.deny("Already seated. Dismount first.");
        if (children.getOrDefault(carrier, new EnumMap<>(SeatSlot.class)).containsKey(slot))
            return CarryResult.deny("That seat is occupied.");
        if (subtree(rider).contains(carrier)) return CarryResult.deny("A carry tree cannot contain a cycle.");
        UUID root = root(carrier);
        int mergedCarried = subtree(root).size() + subtree(rider).size() - 1;
        if (mergedCarried > Math.min(100, maxCarried)) return CarryResult.deny("This carry tree is at its capacity.");
        if (depth(carrier) + 1 + deepestBelow(rider) > Math.min(100, maxDepth))
            return CarryResult.deny("This carry tree is too deep.");
        return CarryResult.ok();
    }

    public CarryResult attach(UUID carrier, UUID rider, SeatSlot slot, int maxCarried, int maxDepth) {
        CarryResult result = mayAttach(carrier, rider, slot, maxCarried, maxDepth);
        if (!result.success()) return result;
        Edge edge = new Edge(carrier, rider, slot);
        parents.put(rider, edge);
        children.computeIfAbsent(carrier, ignored -> new EnumMap<>(SeatSlot.class)).put(slot, rider);
        return result;
    }

    public Edge detach(UUID rider) {
        Edge edge = parents.remove(rider);
        if (edge != null) {
            var slots = children.get(edge.carrier());
            if (slots != null) {
                slots.remove(edge.slot());
                if (slots.isEmpty()) children.remove(edge.carrier());
            }
        }
        return edge;
    }

    public Edge parent(UUID rider) { return parents.get(rider); }
    public boolean isCarried(UUID rider) { return parents.containsKey(rider); }
    public boolean hasChildren(UUID carrier) { return children.containsKey(carrier); }
    public int edgeCount() { return parents.size(); }
    public Collection<Edge> edges() { return List.copyOf(parents.values()); }

    public UUID root(UUID entity) {
        UUID current = entity;
        for (int i = 0; i <= 100 && parents.containsKey(current); i++) current = parents.get(current).carrier();
        return current;
    }

    public int depth(UUID entity) {
        int depth = 0;
        while (parents.containsKey(entity)) {
            entity = parents.get(entity).carrier();
            if (++depth > 100) throw new IllegalStateException("Invalid carry graph cycle");
        }
        return depth;
    }

    public List<UUID> children(UUID carrier) {
        var slots = children.get(carrier);
        return slots == null ? List.of() : List.copyOf(slots.values());
    }

    /** Stable breadth first order, including the requested node. */
    public List<UUID> subtree(UUID root) {
        List<UUID> result = new ArrayList<>();
        ArrayDeque<UUID> queue = new ArrayDeque<>();
        Set<UUID> seen = new HashSet<>();
        queue.add(root);
        while (!queue.isEmpty()) {
            UUID node = queue.removeFirst();
            if (!seen.add(node)) throw new IllegalStateException("Duplicate membership in carry graph");
            result.add(node);
            queue.addAll(children(node));
        }
        return result;
    }

    public List<Edge> subtreeEdges(UUID root) {
        List<Edge> result = new ArrayList<>();
        for (UUID node : subtree(root)) {
            Edge edge = parents.get(node);
            if (edge != null && !node.equals(root)) result.add(edge);
        }
        return result;
    }

    public Set<UUID> roots() {
        Set<UUID> result = new LinkedHashSet<>();
        for (Edge edge : parents.values()) result.add(root(edge.carrier()));
        return result;
    }

    private int deepestBelow(UUID root) {
        int base = depth(root);
        int deepest = 0;
        for (UUID id : subtree(root)) deepest = Math.max(deepest, depth(id) - base);
        return deepest;
    }
}
