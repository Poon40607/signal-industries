package dev.signalindustries.core.network;

import dev.signalindustries.core.network.PortSpec.Direction;
import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayList;
import java.util.List;

/**
 * All nodes that are connected to each other, and the value they share on each channel. A network
 * is never edited after it is built: when its topology changes it becomes stale and is replaced.
 */
final class SignalNetwork {
    final List<SignalNode> nodes = new ArrayList<>();

    /** Only channels that a port uses have an entry. */
    final Channel[] channels = new Channel[SignalEngine.CHANNELS];

    boolean stale;

    void add(SignalNode node) {
        nodes.add(node);
        if (node instanceof Port port) {
            Channel channel = channels[port.spec.channel()];
            if (channel == null) {
                channel = channels[port.spec.channel()] = new Channel();
            }
            (port.spec.direction() == Direction.OUTPUT ? channel.outputs : channel.inputs).add(port);
        }
    }

    AnalogSignal signal(int channel) {
        return channels[channel] == null ? AnalogSignal.ZERO : channels[channel].value;
    }

    static final class Channel {
        final List<Port> outputs = new ArrayList<>();
        final List<Port> inputs = new ArrayList<>();
        AnalogSignal value = AnalogSignal.ZERO;
        boolean queued;
    }
}
