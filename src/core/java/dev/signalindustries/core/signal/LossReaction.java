package dev.signalindustries.core.signal;

/**
 * What a machine does after it has lost its signal. The order is part of the network protocol, and the names
 * are part of saved worlds.
 */
public enum LossReaction {
    /** Switches off. Safe for most machines, so it is the default. */
    OFF,
    /** Goes on with the last signal. */
    KEEP,
    /** Runs at full power, for example a pump that must not let anything overflow. */
    FULL;

    public AnalogSignal react(AnalogSignal last) {
        return switch (this) {
            case OFF -> AnalogSignal.ZERO;
            case KEEP -> last;
            case FULL -> AnalogSignal.FULL;
        };
    }
}
