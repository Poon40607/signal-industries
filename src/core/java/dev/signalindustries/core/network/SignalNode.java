package dev.signalindustries.core.network;

import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** A vertex of the signal graph: one cable segment, or one port of a device. */
public sealed class SignalNode permits Port {
    final SignalEngine engine;

    /** See {@link SignalEngine#addCable(long)}. */
    final long region;

    /** A list, because a block has at most six neighbours. */
    final List<SignalNode> neighbours = new ArrayList<>(2);

    /** Null until the graph has assigned one, and again after removal. */
    Fragment fragment;

    /** Whether the graph contains this node. Lags behind {@link #removed} until the next step. */
    boolean attached;

    /** Set as soon as the caller asks for removal. */
    boolean removed;

    SignalNode(SignalEngine engine, long region) {
        this.engine = engine;
        this.region = region;
    }

    final SignalNetwork network() {
        return fragment == null ? null : fragment.network;
    }

    /**
     * The value this node's network carried in the most recent step, or 0 if there was no signal.
     * Consistent across nodes unless {@link SignalEngine#tick} last returned false.
     */
    public final AnalogSignal signal(int channel) {
        AnalogSignal signal = signalOrNull(channel);
        return signal == null ? AnalogSignal.ZERO : signal;
    }

    /** Whether any output drove this channel in the most recent step, even if it was with 0. */
    public final boolean hasSignal(int channel) {
        return signalOrNull(channel) != null;
    }

    private AnalogSignal signalOrNull(int channel) {
        Objects.checkIndex(channel, SignalEngine.CHANNELS);
        SignalNetwork network = network();
        return network == null ? null : network.signal(channel);
    }
}
