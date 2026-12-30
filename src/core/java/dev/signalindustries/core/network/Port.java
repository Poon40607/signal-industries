package dev.signalindustries.core.network;

import dev.signalindustries.core.signal.AnalogSignal;

/** A device's connection to one channel of a network. */
final class Port extends SignalNode {
    final SignalDevice device;
    final PortSpec spec;

    /** Belongs to {@link #fragment} and is valid only while that is not null. */
    PortGroup group;

    /** Input: the value last delivered to the device. Output: the value driving the network. */
    AnalogSignal value = AnalogSignal.ZERO;

    /** Output only: a value written in this step that takes effect in the next, or null. */
    AnalogSignal staged;

    Port(SignalEngine engine, long region, SignalDevice device, PortSpec spec) {
        super(engine, region);
        this.device = device;
        this.spec = spec;
    }
}
