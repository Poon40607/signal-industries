package dev.signalindustries.core.network;

import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** A vertex of the signal graph: one cable segment, or one port of a device. */
public sealed class SignalNode permits Port {
    final SignalEngine engine;

    /** A list, because a block has at most six neighbours. */
    final List<SignalNode> neighbours = new ArrayList<>(2);

    /** Null until the graph has assigned one, and again after removal. */
    SignalNetwork network;

    /** Whether the graph contains this node. Lags behind {@link #removed} until the next step. */
    boolean attached;

    /** Set as soon as the caller asks for removal. */
    boolean removed;

    SignalNode(SignalEngine engine) {
        this.engine = engine;
    }

    /**
     * The value this node's network carried in the most recent step. Consistent across nodes
     * unless {@link SignalEngine#tick} last returned false.
     */
    public final AnalogSignal signal(int channel) {
        Objects.checkIndex(channel, SignalEngine.CHANNELS);
        return network == null ? AnalogSignal.ZERO : network.signal(channel);
    }
}
