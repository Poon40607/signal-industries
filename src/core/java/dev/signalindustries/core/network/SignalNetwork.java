package dev.signalindustries.core.network;

import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayList;
import java.util.List;

/**
 * Fragments that are connected to each other, and the value they share on each channel. A network
 * is never edited after it is built: when its fragments change it becomes stale and is replaced.
 */
final class SignalNetwork {
    final List<Fragment> fragments = new ArrayList<>(2);

    /** Only channels that a port uses have an entry. */
    final Channel[] channels = new Channel[SignalEngine.CHANNELS];

    boolean stale;

    void add(Fragment fragment) {
        fragments.add(fragment);
        for (PortGroup group : fragment.groups) {
            if (channels[group.channel] == null) {
                channels[group.channel] = new Channel();
            }
            group.networkChannel = channels[group.channel];
            group.networkChannel.groups.add(group);
        }
    }

    /** Null if there is no signal. */
    AnalogSignal signal(int channel) {
        return channels[channel] == null ? null : channels[channel].value;
    }

    static final class Channel {
        final List<PortGroup> groups = new ArrayList<>(2);
        AnalogSignal value;
        boolean queued;
    }
}
