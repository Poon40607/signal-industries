package dev.signalindustries.core.network;

import dev.signalindustries.core.signal.AnalogSignal;

/** A device's connection to one channel of a network. */
final class Port extends SignalNode {
    final SignalDevice device;
    final PortSpec spec;

    /** Belongs to {@link #fragment} and is valid only while that is not null. */
    PortGroup group;

    /** Input: the value last delivered to the device. Output: the value driving the network. */
    AnalogSignal value;

    /** Output only: whether the device has written in this step. */
    boolean written;

    /** Output only: what the device has written. It takes effect in the next step. */
    AnalogSignal staged;

    Port(SignalEngine engine, long region, SignalDevice device, PortSpec spec) {
        super(engine, region);
        this.device = device;
        this.spec = spec;
    }

    void write(AnalogSignal newValue) {
        written = true;
        staged = newValue;
    }

    /** Input ports have no value to send, so this does nothing to them. */
    void stop() {
        dropWritten();
        if (spec.direction() == PortSpec.Direction.OUTPUT) {
            written = true;
        }
    }

    void dropWritten() {
        written = false;
        staged = null;
    }
}
