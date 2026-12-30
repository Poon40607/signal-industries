package dev.signalindustries.core.network;

import dev.signalindustries.core.signal.AnalogSignal;

/**
 * What a device does with its inputs. The engine calls it once after the device is added, again
 * whenever an input value changes, and after {@link SignalEngine#wake}.
 */
@FunctionalInterface
public interface DeviceLogic {
    void evaluate(Ports ports);

    /**
     * Extra work of one {@link #evaluate} call, in the units of {@link SignalEngine#tick}. A device that
     * calculates a lot has to declare it, so that many of them cannot make a tick too long.
     */
    default int work() {
        return 0;
    }

    /** Access to the device's own ports. Valid only during the {@link #evaluate} call. */
    interface Ports {
        /** The value on the network at the start of this step. */
        AnalogSignal read(int inputPort);

        /**
         * Drives the network with this value from the next step on, until another value is written
         * or the device is removed. Outputs that are not written keep their value.
         */
        void write(int outputPort, AnalogSignal value);
    }
}
