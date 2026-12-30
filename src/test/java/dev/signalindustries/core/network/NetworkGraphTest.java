package dev.signalindustries.core.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class NetworkGraphTest {
    private final NetworkGraph graph = new NetworkGraph();
    private final List<SignalNetwork> built = new ArrayList<>();

    @Test
    void unconnectedNodesAreSeparateNetworks() {
        SignalNode[] n = nodes(2);
        rebuild();
        assertNotNull(n[0].network);
        assertNotSame(n[0].network, n[1].network);
    }

    @Test
    void connectingMergesNetworks() {
        SignalNode[] n = line(4);
        graph.disconnect(n[1], n[2]);
        rebuild();
        SignalNetwork left = n[0].network;
        SignalNetwork right = n[3].network;
        assertNotSame(left, right);

        graph.connect(n[1], n[2]);
        rebuild();
        assertOneNetwork(n);
        assertTrue(left.stale && right.stale, "replaced networks must be marked stale");
    }

    @Test
    void removingABridgeSplitsTheNetwork() {
        SignalNode[] n = line(5);
        rebuild();
        graph.remove(n[2]);
        rebuild();
        assertNull(n[2].network);
        assertOneNetwork(n[0], n[1]);
        assertOneNetwork(n[3], n[4]);
        assertNotSame(n[0].network, n[3].network);
    }

    @Test
    void aRingStaysConnectedUntilItIsCutTwice() {
        SignalNode[] n = line(6);
        graph.connect(n[5], n[0]);
        rebuild();
        assertOneNetwork(n);

        graph.disconnect(n[0], n[1]);
        rebuild();
        assertOneNetwork(n);

        graph.disconnect(n[3], n[4]);
        rebuild();
        assertOneNetwork(n[1], n[2], n[3]);
        assertOneNetwork(n[4], n[5], n[0]);
        assertNotSame(n[0].network, n[1].network);
    }

    @Test
    void closingALoopNeedsNoRebuild() {
        SignalNode[] n = line(4);
        rebuild();
        graph.connect(n[3], n[0]);
        assertFalse(graph.needsRebuild());
    }

    @Test
    void rebuildsOnlyTheAffectedNetworks() {
        SignalNode[] changed = line(3);
        SignalNode[] untouched = line(3);
        rebuild();
        SignalNetwork before = untouched[0].network;
        built.clear();

        graph.remove(changed[1]);
        rebuild();
        assertSame(before, untouched[0].network);
        assertFalse(before.stale);
        assertEquals(2, built.size());
    }

    @Test
    void handlesNodesThatComeAndGoWithinOneRebuild() {
        SignalNode[] n = line(3);
        graph.remove(n[1]);
        rebuild();
        assertNull(n[1].network);
        assertEquals(2, built.size());
        assertNotSame(n[0].network, n[2].network);
    }

    /** A recursive search would overflow the stack here. */
    @Test
    void handlesVeryLongCables() {
        SignalNode[] n = line(200_000);
        rebuild();
        assertSame(n[0].network, n[n.length - 1].network);
        assertEquals(n.length, n[0].network.nodes.size());
    }

    private SignalNode[] nodes(int count) {
        SignalNode[] nodes = new SignalNode[count];
        for (int i = 0; i < count; i++) {
            nodes[i] = new SignalNode(null);
            graph.add(nodes[i]);
        }
        return nodes;
    }

    private SignalNode[] line(int count) {
        SignalNode[] nodes = nodes(count);
        for (int i = 1; i < count; i++) {
            graph.connect(nodes[i - 1], nodes[i]);
        }
        return nodes;
    }

    private void rebuild() {
        while (graph.needsRebuild()) {
            graph.rebuildNext(built::add);
        }
    }

    private static void assertOneNetwork(SignalNode... nodes) {
        for (SignalNode node : nodes) {
            assertSame(nodes[0].network, node.network);
        }
        assertEquals(nodes.length, nodes[0].network.nodes.size());
    }
}
