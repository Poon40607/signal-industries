package dev.signalindustries.core.network;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Consumer;

/**
 * The connections between nodes, and their division into fragments and networks.
 *
 * <p>Connected nodes of the same region form a {@link Fragment}, and connected fragments form a
 * {@link SignalNetwork}. After a change, only the fragments it touched are searched node by node.
 * Everything else in the network is searched fragment by fragment. See
 * docs/adr/0007-regions-in-signal-networks.md.
 *
 * <p>Edits are cheap: they only mark fragments and networks as stale. {@link #rebuildNext} then
 * replaces them by breadth-first search in small pieces, so the caller can spread a large rebuild
 * over time. The graph must not be edited while {@link #needsRebuild} is true, except to add more
 * edits before the first rebuild call.
 */
final class NetworkGraph {
    private final Consumer<Fragment> onFragmentBuilt;
    private final Consumer<SignalNetwork> onNetworkBuilt;

    private final Deque<SignalNode> unassignedNodes = new ArrayDeque<>();
    private final Deque<Fragment> staleFragments = new ArrayDeque<>();
    /** Position in the node list of the first stale fragment. */
    private int nodeCursor;
    private final Deque<SignalNode> nodeFrontier = new ArrayDeque<>();
    private Fragment buildingFragment;

    private final Deque<Fragment> unassignedFragments = new ArrayDeque<>();
    private final Deque<SignalNetwork> staleNetworks = new ArrayDeque<>();
    /** Position in the fragment list of the first stale network. */
    private int fragmentCursor;
    private final Deque<Fragment> fragmentFrontier = new ArrayDeque<>();
    private SignalNetwork buildingNetwork;

    /** The callbacks receive everything that is built, always all new fragments before the networks. */
    NetworkGraph(Consumer<Fragment> onFragmentBuilt, Consumer<SignalNetwork> onNetworkBuilt) {
        this.onFragmentBuilt = onFragmentBuilt;
        this.onNetworkBuilt = onNetworkBuilt;
    }

    void add(SignalNode node) {
        node.attached = true;
        unassignedNodes.add(node);
    }

    void remove(SignalNode node) {
        for (SignalNode neighbour : node.neighbours) {
            neighbour.neighbours.remove(node);
            if (neighbour.region != node.region) {
                removeExit(neighbour, node);
            }
        }
        node.neighbours.clear();
        markStale(node.fragment);
        node.fragment = null;
        node.attached = false;
    }

    void connect(SignalNode a, SignalNode b) {
        if (a.neighbours.contains(b)) {
            return;
        }
        a.neighbours.add(b);
        b.neighbours.add(a);
        if (a.region != b.region) {
            addExit(a, b);
            addExit(b, a);
        }
        // An extra connection inside one network closes a loop and changes nothing else. Inside one
        // region that has to hold for the fragment too.
        if (a.region == b.region && a.fragment != b.fragment) {
            markStale(a.fragment);
            markStale(b.fragment);
        } else if (a.network() != b.network()) {
            markStale(a.network());
            markStale(b.network());
        }
    }

    void disconnect(SignalNode a, SignalNode b) {
        if (a.neighbours.remove(b)) {
            b.neighbours.remove(a);
            if (a.region == b.region) {
                markStale(a.fragment);
            } else {
                removeExit(a, b);
                removeExit(b, a);
                markStale(a.network());
            }
        }
    }

    /** If the node has no fragment yet, this happens when its fragment is built. */
    private static void addExit(SignalNode node, SignalNode outside) {
        if (node.fragment != null) {
            node.fragment.exits.add(outside);
        }
    }

    private static void removeExit(SignalNode node, SignalNode outside) {
        if (node.fragment != null) {
            node.fragment.exits.remove(outside);
        }
    }

    private void markStale(Fragment fragment) {
        if (fragment != null && !fragment.stale) {
            fragment.stale = true;
            staleFragments.add(fragment);
            markStale(fragment.network);
        }
    }

    private void markStale(SignalNetwork network) {
        if (network != null && !network.stale) {
            network.stale = true;
            staleNetworks.add(network);
        }
    }

    boolean needsRebuild() {
        return needsFragments() || !fragmentFrontier.isEmpty() || !staleNetworks.isEmpty()
            || !unassignedFragments.isEmpty();
    }

    private boolean needsFragments() {
        return !nodeFrontier.isEmpty() || !staleFragments.isEmpty() || !unassignedNodes.isEmpty();
    }

    /**
     * Processes one node, or one fragment once all fragments are complete.
     *
     * @return the work done, in nodes, connections and fragments visited
     */
    int rebuildNext() {
        return needsFragments() ? buildFragments() : buildNetworks();
    }

    private int buildFragments() {
        if (nodeFrontier.isEmpty()) {
            SignalNode seed = nextNode();
            if (seed != null && seed.attached && (seed.fragment == null || seed.fragment.stale)) {
                buildingFragment = new Fragment();
                seed.fragment = buildingFragment;
                nodeFrontier.add(seed);
            }
            return 1;
        }

        SignalNode node = nodeFrontier.remove();
        buildingFragment.add(node);
        for (SignalNode neighbour : node.neighbours) {
            if (neighbour.region != node.region) {
                buildingFragment.exits.add(neighbour);
            } else if (neighbour.fragment != buildingFragment) {
                neighbour.fragment = buildingFragment;
                nodeFrontier.add(neighbour);
            }
        }
        int work = 1 + node.neighbours.size();
        if (nodeFrontier.isEmpty()) {
            unassignedFragments.add(buildingFragment);
            onFragmentBuilt.accept(buildingFragment);
            buildingFragment = null;
        }
        return work;
    }

    private SignalNode nextNode() {
        Fragment fragment = staleFragments.peek();
        if (fragment == null) {
            return unassignedNodes.poll();
        }
        if (nodeCursor < fragment.nodes.size()) {
            return fragment.nodes.get(nodeCursor++);
        }
        staleFragments.remove();
        nodeCursor = 0;
        return null;
    }

    private int buildNetworks() {
        if (fragmentFrontier.isEmpty()) {
            Fragment seed = nextFragment();
            if (seed != null && !seed.stale && (seed.network == null || seed.network.stale)) {
                buildingNetwork = new SignalNetwork();
                seed.network = buildingNetwork;
                fragmentFrontier.add(seed);
            }
            return 1;
        }

        Fragment fragment = fragmentFrontier.remove();
        buildingNetwork.add(fragment);
        for (SignalNode exit : fragment.exits) {
            if (exit.fragment.network != buildingNetwork) {
                exit.fragment.network = buildingNetwork;
                fragmentFrontier.add(exit.fragment);
            }
        }
        int work = 1 + fragment.groups.size() + fragment.exits.size();
        if (fragmentFrontier.isEmpty()) {
            onNetworkBuilt.accept(buildingNetwork);
            buildingNetwork = null;
        }
        return work;
    }

    private Fragment nextFragment() {
        SignalNetwork network = staleNetworks.peek();
        if (network == null) {
            return unassignedFragments.poll();
        }
        if (fragmentCursor < network.fragments.size()) {
            return network.fragments.get(fragmentCursor++);
        }
        staleNetworks.remove();
        fragmentCursor = 0;
        return null;
    }
}
