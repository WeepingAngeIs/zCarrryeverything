package dev.anya.carryeverything.carry;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CarryGraphTest {
    private static UUID id(int n) { return new UUID(0, n); }

    @Test void branchingTreeSupportsNestedHandsAndSeatsWithoutDuplicateMembership() {
        CarryGraph graph = new CarryGraph();
        assertTrue(graph.attach(id(1), id(2), SeatSlot.HEAD, 100, 100).success());
        assertTrue(graph.attach(id(1), id(3), SeatSlot.LEFT_SHOULDER, 100, 100).success());
        assertTrue(graph.attach(id(1), id(4), SeatSlot.RIGHT_SHOULDER, 100, 100).success());
        assertTrue(graph.attach(id(1), id(5), SeatSlot.HAND, 100, 100).success());
        assertTrue(graph.attach(id(2), id(6), SeatSlot.HAND, 100, 100).success());
        assertTrue(graph.attach(id(3), id(7), SeatSlot.HEAD, 100, 100).success());
        assertEquals(List.of(id(1), id(2), id(3), id(4), id(5), id(6), id(7)), graph.subtree(id(1)));
        assertEquals(id(1), graph.root(id(6)));
        assertEquals(2, graph.depth(id(6)));
        assertFalse(graph.attach(id(7), id(2), SeatSlot.HEAD, 100, 100).success());
        assertFalse(graph.attach(id(7), id(1), SeatSlot.HEAD, 100, 100).success());
        assertEquals(6, graph.edgeCount());
        assertEquals(graph.subtree(id(1)).size(), new HashSet<>(graph.subtree(id(1))).size());
    }

    @Test void occupiedSeatAndSelfCarryFailAtomically() {
        CarryGraph graph = new CarryGraph();
        assertFalse(graph.attach(id(1), id(1), SeatSlot.HEAD, 100, 100).success());
        assertTrue(graph.attach(id(1), id(2), SeatSlot.HEAD, 100, 100).success());
        assertFalse(graph.attach(id(1), id(3), SeatSlot.HEAD, 100, 100).success());
        assertEquals(List.of(id(1), id(2)), graph.subtree(id(1)));
        assertNull(graph.parent(id(3)));
    }

    @Test void mergingPreexistingSubtreesChecksCombinedCapacityAndResultingDepth() {
        CarryGraph graph = new CarryGraph();
        assertTrue(graph.attach(id(1), id(2), SeatSlot.HEAD, 100, 100).success());
        assertTrue(graph.attach(id(3), id(4), SeatSlot.HAND, 100, 100).success());
        assertFalse(graph.attach(id(2), id(3), SeatSlot.HEAD, 2, 100).success());
        assertFalse(graph.attach(id(2), id(3), SeatSlot.HEAD, 100, 2).success());
        assertEquals(2, graph.roots().size());
        assertNull(graph.parent(id(3)));
        assertTrue(graph.attach(id(2), id(3), SeatSlot.HEAD, 3, 3).success());
        assertEquals(3, graph.depth(id(4)));
    }

    @Test void oneHundredCarriedMembersMeansOneHundredEdgesAndOneRoot() {
        CarryGraph graph = new CarryGraph();
        List<UUID> breadth = new ArrayList<>();
        breadth.add(id(1));
        for (int n = 2; n <= 101; n++) {
            int parentIndex = (n - 2) / SeatSlot.values().length;
            SeatSlot slot = SeatSlot.values()[(n - 2) % SeatSlot.values().length];
            UUID next = id(n);
            assertTrue(graph.attach(breadth.get(parentIndex), next, slot, 100, 100).success());
            breadth.add(next);
        }
        assertEquals(100, graph.edgeCount());
        assertEquals(101, graph.subtree(id(1)).size());
        assertFalse(graph.attach(id(101), id(102), SeatSlot.HEAD, 100, 100).success());
        assertEquals(100, graph.edgeCount());
        assertFalse(graph.attach(id(101), id(102), SeatSlot.HEAD, 1000, 1000).success(),
                "The hard ceiling must not disappear if configuration is malformed");
    }

    @Test void detachingMiddleMemberPreservesItsSubtreeAndUnrelatedBranches() {
        CarryGraph graph = new CarryGraph();
        graph.attach(id(1), id(2), SeatSlot.HEAD, 100, 100);
        graph.attach(id(1), id(3), SeatSlot.HAND, 100, 100);
        graph.attach(id(2), id(4), SeatSlot.HEAD, 100, 100);
        assertEquals(List.of(id(2), id(4)), graph.subtree(id(2)));
        graph.detach(id(2));
        assertEquals(List.of(id(1), id(3)), graph.subtree(id(1)));
        assertEquals(List.of(id(2), id(4)), graph.subtree(id(2)));
        assertEquals(id(2), graph.root(id(4)));
        assertNull(graph.detach(id(999)));
        assertEquals(2, graph.edgeCount());
    }
}
