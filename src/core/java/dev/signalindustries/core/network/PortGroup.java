package dev.signalindustries.core.network;

import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayList;
import java.util.List;

/** The ports of one fragment on one channel. */
final class PortGroup {
    final int channel;
    final List<Port> outputs = new ArrayList<>(2);
    final List<Port> inputs = new ArrayList<>(2);

    /** Set when the fragment joins a network. */
    SignalNetwork.Channel networkChannel;

    /** The strongest value of the outputs. */
    AnalogSignal strongest;

    /** The value that every input has received. Valid only with {@link #hasDelivered}. */
    AnalogSignal delivered;

    /** False if the inputs may have different values. */
    boolean hasDelivered;

    boolean queued;

    PortGroup(int channel) {
        this.channel = channel;
    }
}
