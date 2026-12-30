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
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class NetworkGraphTest {
    private final List<Fragment> fragments = new ArrayList<>();
    private final List<SignalNetwork> built = new ArrayList<>();
    private final NetworkGraph graph = new NetworkGraph(fragments::add, built::add);

    @Test
    void unconnectedNodesAreSeparateNetworks() {
        SignalNode[] n = nodes(2);
        rebuild();
        assertNotNull(n[0].network());
        assertNotSame(n[0].network(), n[1].network());
    }

    @Test
    void connectingMergesNetworks() {
        SignalNode[] n = line(4);
        graph.disconnect(n[1], n[2]);
        rebuild();
        SignalNetwork left = n[0].network();
        SignalNetwork right = n[3].network();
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
        assertNull(n[2].network());
        assertOneNetwork(n[0], n[1]);
        assertOneNetwork(n[3], n[4]);
        assertNotSame(n[0].network(), n[3].network());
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
        assertNotSame(n[0].network(), n[1].network());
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
        SignalNetwork before = untouched[0].network();
        built.clear();

        graph.remove(changed[1]);
        rebuild();
        assertSame(before, untouched[0].network());
        assertFalse(before.stale);
        assertEquals(2, built.size());
    }

    @Test
    void handlesNodesThatComeAndGoWithinOneRebuild() {
        SignalNode[] n = line(3);
        graph.remove(n[1]);
        rebuild();
        assertNull(n[1].network());
        assertEquals(2, built.size());
        assertNotSame(n[0].network(), n[2].network());
    }

    /** A recursive search would overflow the stack here. */
    @Test
    void handlesVeryLongCables() {
        SignalNode[] n = line(200_000);
        rebuild();
        assertSame(n[0].network(), n[n.length - 1].network());
        assertEquals(n.length, size(n[0].network()));
    }

    @Test
    void regionsDivideANetworkIntoFragments() {
        SignalNode[] n = line(9, 3);
        rebuild();
        assertOneNetwork(n);
        assertEquals(3, n[0].network().fragments.size());
        assertSame(n[3].fragment, n[5].fragment);
        assertNotSame(n[2].fragment, n[3].fragment);
    }

    @Test
    void aSplitReplacesOnlyTheFragmentThatWasTouched() {
        SignalNode[] n = line(9, 3);
        rebuild();
        Fragment left = n[0].fragment;
        Fragment right = n[8].fragment;
        fragments.clear();
        built.clear();

        graph.remove(n[4]);
        rebuild();
        assertOneNetwork(n[0], n[1], n[2], n[3]);
        assertOneNetwork(n[5], n[6], n[7], n[8]);
        assertSame(left, n[0].fragment);
        assertSame(right, n[8].fragment);
        assertEquals(2, fragments.size());
        assertEquals(2, built.size());
    }

    @Test
    void cuttingAndRepairingBetweenTwoRegionsReplacesNoFragment() {
        SignalNode[] n = line(6, 3);
        rebuild();
        fragments.clear();
        graph.disconnect(n[2], n[3]);
        rebuild();
        assertOneNetwork(n[0], n[1], n[2]);
        assertOneNetwork(n[3], n[4], n[5]);

        graph.connect(n[2], n[3]);
        rebuild();
        assertOneNetwork(n);
        assertTrue(fragments.isEmpty());
    }

    /** The two ends share a region but are connected only through the other one. */
    @Test
    void aRegionCanContainSeveralFragmentsOfOneNetwork() {
        SignalNode[] n = {node(1), node(2), node(1)};
        graph.connect(n[0], n[1]);
        graph.connect(n[1], n[2]);
        rebuild();
        assertOneNetwork(n);
        assertNotSame(n[0].fragment, n[2].fragment);

        graph.connect(n[2], n[0]);
        rebuild();
        assertOneNetwork(n);
        assertSame(n[0].fragment, n[2].fragment);

        graph.remove(n[1]);
        rebuild();
        assertOneNetwork(n[0], n[2]);
    }

    /** The reason for regions. Without them the cost is about four units per cable. */
    @Test
    void theCostOfASplitDependsOnTheRegionAndTheNumberOfFragments() {
        SignalNode[] n = line(16_000, 16);
        rebuild();
        graph.remove(n[8_000]);
        int work = rebuild();
        // 16 nodes with up to 5 units each, and 1000 fragments with up to 5.
        assertTrue(work < 5_200, "work was " + work);

        SignalNode[] whole = line(16_000);
        rebuild();
        graph.remove(whole[8_000]);
        assertTrue(rebuild() > 60_000);
    }

    private SignalNode node(long region) {
        SignalNode node = new SignalNode(null, region);
        graph.add(node);
        return node;
    }

    private SignalNode[] nodes(int count) {
        return IntStream.range(0, count).mapToObj(i -> node(0)).toArray(SignalNode[]::new);
    }

    private SignalNode[] line(int count) {
        return connect(nodes(count));
    }

    /** Every so many nodes, the next region starts. */
    private SignalNode[] line(int count, int nodesPerRegion) {
        return connect(IntStream.range(0, count).mapToObj(i -> node(i / nodesPerRegion)).toArray(SignalNode[]::new));
    }

    private SignalNode[] connect(SignalNode[] nodes) {
        for (int i = 1; i < nodes.length; i++) {
            graph.connect(nodes[i - 1], nodes[i]);
        }
        return nodes;
    }

    /** Returns the work done. */
    private int rebuild() {
        int work = 0;
        while (graph.needsRebuild()) {
            work += graph.rebuildNext();
        }
        return work;
    }

    private static int size(SignalNetwork network) {
        return network.fragments.stream().mapToInt(fragment -> fragment.nodes.size()).sum();
    }

    private static void assertOneNetwork(SignalNode... nodes) {
        for (SignalNode node : nodes) {
            assertSame(nodes[0].network(), node.network());
        }
        assertEquals(nodes.length, size(nodes[0].network()));
    }
}
