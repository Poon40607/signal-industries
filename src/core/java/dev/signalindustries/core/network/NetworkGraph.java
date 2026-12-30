package dev.signalindustries.core.network;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Consumer;

/**
 * The connections between nodes, and their division into networks.
 *
 * <p>Edits are cheap: they only mark the networks they affect as stale. {@link #rebuildNext} then
 * replaces stale networks by breadth-first search, one node per call, so the caller can spread a
 * large rebuild over time. Unaffected networks are never visited. The graph must not be edited
 * while {@link #needsRebuild} is true, except to add more edits before the first rebuild call.
 */
final class NetworkGraph {
    private final Deque<SignalNode> unassigned = new ArrayDeque<>();
    private final Deque<SignalNetwork> stale = new ArrayDeque<>();
    /** Position in the node list of the first stale network. */
    private int staleCursor;

    private final Deque<SignalNode> frontier = new ArrayDeque<>();
    private SignalNetwork building;

    void add(SignalNode node) {
        node.attached = true;
        unassigned.add(node);
    }

    void remove(SignalNode node) {
        for (SignalNode neighbour : node.neighbours) {
            neighbour.neighbours.remove(node);
        }
        node.neighbours.clear();
        markStale(node.network);
        node.network = null;
        node.attached = false;
    }

    void connect(SignalNode a, SignalNode b) {
        if (a.neighbours.contains(b)) {
            return;
        }
        a.neighbours.add(b);
        b.neighbours.add(a);
        // An extra connection inside one network closes a loop and changes nothing else.
        if (a.network != b.network) {
            markStale(a.network);
            markStale(b.network);
        }
    }

    void disconnect(SignalNode a, SignalNode b) {
        if (a.neighbours.remove(b)) {
            b.neighbours.remove(a);
            markStale(a.network);
        }
    }

    private void markStale(SignalNetwork network) {
        if (network != null && !network.stale) {
            network.stale = true;
            stale.add(network);
        }
    }

    boolean needsRebuild() {
        return !frontier.isEmpty() || !stale.isEmpty() || !unassigned.isEmpty();
    }

    /**
     * Processes one node.
     *
     * @param onBuilt receives each network that is completed
     * @return the work done, in nodes and connections visited
     */
    int rebuildNext(Consumer<SignalNetwork> onBuilt) {
        if (frontier.isEmpty()) {
            SignalNode seed = nextSeed();
            if (seed != null && seed.attached && (seed.network == null || seed.network.stale)) {
                building = new SignalNetwork();
                seed.network = building;
                frontier.add(seed);
            }
            return 1;
        }

        SignalNode node = frontier.remove();
        building.add(node);
        for (SignalNode neighbour : node.neighbours) {
            if (neighbour.network != building) {
                neighbour.network = building;
                frontier.add(neighbour);
            }
        }
        int work = 1 + node.neighbours.size();
        if (frontier.isEmpty()) {
            onBuilt.accept(building);
            building = null;
        }
        return work;
    }

    private SignalNode nextSeed() {
        SignalNetwork network = stale.peek();
        if (network == null) {
            return unassigned.poll();
        }
        if (staleCursor < network.nodes.size()) {
            return network.nodes.get(staleCursor++);
        }
        stale.remove();
        staleCursor = 0;
        return null;
    }
}
