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

    /**
     * Called when {@link #evaluate} has thrown an exception, which is always a mistake in the program and
     * never the fault of a player. The device is then not evaluated again, and its outputs stop. Without
     * an implementation, the exception reaches the caller of {@link SignalEngine#tick}.
     */
    default void failed(RuntimeException error) {
        throw error;
    }

    /** Access to the device's own ports. Valid only during the {@link #evaluate} call. */
    interface Ports {
        /** The value on the network at the start of this step, or 0 if there is no signal. */
        AnalogSignal read(int inputPort);

        /** Whether any output drives this channel of the network, even if it is with 0. */
        boolean hasSignal(int inputPort);

        /**
         * Drives the network with this value from the next step on, until another value is written, the
         * output stops or the device is removed. Outputs that are not written keep their value, and before
         * the first write they send no signal.
         */
        void write(int outputPort, AnalogSignal value);

        /** Sends no signal from the next step on. */
        void stop(int outputPort);
    }
}
