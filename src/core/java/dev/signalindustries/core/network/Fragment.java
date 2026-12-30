package dev.signalindustries.core.network;

import dev.signalindustries.core.network.PortSpec.Direction;
import java.util.ArrayList;
import java.util.List;

/**
 * Nodes of one region that are connected to each other without leaving the region. When their
 * connections change, the fragment becomes stale and is replaced.
 */
final class Fragment {
    final List<SignalNode> nodes = new ArrayList<>();

    /**
     * The other end of every connection to another region. This is the only part of a fragment that
     * changes, so that changes on one side of a border do not replace the fragment on the other side.
     */
    final List<SignalNode> exits = new ArrayList<>(2);

    /** One for each channel that a port in this fragment uses. */
    final List<PortGroup> groups = new ArrayList<>(2);

    /** Null only during a rebuild. */
    SignalNetwork network;

    boolean stale;

    void add(SignalNode node) {
        nodes.add(node);
        if (node instanceof Port port) {
            port.group = group(port.spec.channel());
            (port.spec.direction() == Direction.OUTPUT ? port.group.outputs : port.group.inputs).add(port);
        }
    }

    private PortGroup group(int channel) {
        for (PortGroup group : groups) {
            if (group.channel == channel) {
                return group;
            }
        }
        PortGroup group = new PortGroup(channel);
        groups.add(group);
        return group;
    }
}
