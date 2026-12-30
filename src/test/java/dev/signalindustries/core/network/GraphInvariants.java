package dev.signalindustries.core.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * What has to be true about the division into fragments and networks after every completed step. A
 * mistake here might show in the signals only much later.
 */
final class GraphInvariants {
    private GraphInvariants() {
    }

    /** @param nodes all nodes of an engine */
    static void check(Collection<SignalNode> nodes) {
        Map<Fragment, Map<SignalNode, Integer>> exits = new HashMap<>();
        Map<Fragment, Integer> sizes = new HashMap<>();
        for (SignalNode node : nodes) {
            assertFalse(node.fragment.stale, "a node belongs to a fragment that was replaced");
            sizes.merge(node.fragment, 1, Integer::sum);
            for (SignalNode neighbour : node.neighbours) {
                if (neighbour.region == node.region) {
                    assertSame(node.fragment, neighbour.fragment);
                } else {
                    exits.computeIfAbsent(node.fragment, key -> new HashMap<>()).merge(neighbour, 1, Integer::sum);
                }
            }
        }

        Set<SignalNetwork> networks = new HashSet<>();
        sizes.forEach((fragment, size) -> {
            assertEquals(size, fragment.nodes.size());
            Map<SignalNode, Integer> actual = new HashMap<>();
            fragment.exits.forEach(exit -> actual.merge(exit, 1, Integer::sum));
            assertEquals(exits.getOrDefault(fragment, Map.of()), actual, "connections to other regions");
            assertFalse(fragment.network.stale, "a fragment belongs to a network that was replaced");
            networks.add(fragment.network);
        });
        assertEquals(sizes.size(), networks.stream().mapToInt(network -> network.fragments.size()).sum());
        assertTrue(networks.stream().allMatch(network -> sizes.keySet().containsAll(network.fragments)));
    }
}
