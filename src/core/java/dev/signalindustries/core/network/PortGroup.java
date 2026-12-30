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
    AnalogSignal strongest = AnalogSignal.ZERO;

    /** The value that every input has received, or null if they may have different ones. */
    AnalogSignal delivered;

    boolean queued;

    PortGroup(int channel) {
        this.channel = channel;
    }
}
