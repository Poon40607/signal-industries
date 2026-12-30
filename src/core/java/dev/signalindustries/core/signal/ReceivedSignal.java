package dev.signalindustries.core.signal;

/**
 * What a device knows about the signal on one of its inputs.
 *
 * <p>When the signal disappears, its last value stays valid for a short time, so that replacing a cable
 * does not stop a plant. Only after that the signal is lost. See docs/adr/0012-lost-signals.md.
 */
public final class ReceivedSignal {
    /** In steps of the engine. One second, if the engine is not overloaded. */
    public static final int TIMEOUT = 20;
    /** The other devices may be in chunks that are loaded later. */
    public static final int TIMEOUT_AFTER_LOADING = 5 * TIMEOUT;

    private enum State {
        /** The device is new or was just loaded, and the signal has not arrived yet. */
        EXPECTED,
        PRESENT,
        /** The signal has disappeared, but not for long enough. */
        KEPT,
        LOST
    }

    private State state;
    /** Null if there has never been a signal. */
    private AnalogSignal last;
    private int stepsLeft;

    private ReceivedSignal(State state, AnalogSignal last, int stepsLeft) {
        this.state = state;
        this.last = last;
        this.stepsLeft = stepsLeft;
    }

    /** For a new device. */
    public ReceivedSignal() {
        this(State.EXPECTED, null, TIMEOUT);
    }

    /**
     * For a device from a saved world.
     *
     * @param last the last value, or null if it is not known
     */
    public static ReceivedSignal afterLoading(AnalogSignal last) {
        return new ReceivedSignal(State.EXPECTED, last, TIMEOUT_AFTER_LOADING);
    }

    /** For a device from a saved world whose signal was already lost. */
    public static ReceivedSignal lost(AnalogSignal last) {
        return new ReceivedSignal(State.LOST, last, 0);
    }

    /**
     * Has to be called in every step in which the signal changes.
     *
     * @param signal null if there is none
     * @return whether to call this in the next step as well, even if nothing changes
     */
    public boolean update(AnalogSignal signal) {
        if (signal != null) {
            state = State.PRESENT;
            last = signal;
            return false;
        }
        if (state == State.PRESENT) {
            state = State.KEPT;
            stepsLeft = TIMEOUT;
        }
        if (state == State.LOST) {
            return false;
        }
        if (stepsLeft == 0) {
            state = State.LOST;
            return false;
        }
        stepsLeft--;
        return true;
    }

    /** Gives a lost signal the usual time to come back. {@link #update} has to be called in the next step. */
    public void expectAgain() {
        if (state == State.LOST) {
            state = last == null ? State.EXPECTED : State.KEPT;
            stepsLeft = TIMEOUT;
        }
    }

    /** Whether the signal has not arrived yet, and may still do. */
    public boolean isExpected() {
        return state == State.EXPECTED;
    }

    public boolean isLost() {
        return state == State.LOST;
    }

    /** The current value, or the last one if there is none. 0 if there has never been a signal. */
    public AnalogSignal lastValue() {
        return last == null ? AnalogSignal.ZERO : last;
    }
}
