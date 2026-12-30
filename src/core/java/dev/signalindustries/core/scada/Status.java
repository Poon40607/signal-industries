package dev.signalindustries.core.scada;

/** What a device is doing. The order is part of the network protocol. */
public enum Status {
    /** There is nothing to say besides the signal, for example of a sensor. */
    NORMAL,
    OFF,
    ON,
    /** A pump that has a signal but cannot move water. */
    BLOCKED,
    /** A controller without a program. */
    NO_PROGRAM,
    RUNNING,
    /** A controller whose program has a mistake or a fault. */
    STOPPED,
    /** The device has a name or is on the dashboard, but there is no connection to it any more. */
    MISSING,
    /** A machine that has lost its signal and does what is set for this case. */
    NO_SIGNAL,
    /** A controller whose program is paused, because it has lost an input. */
    WAITING,
    /** The device, or something on the way to it, is in a chunk that is not loaded or does not run. */
    NOT_LOADED,
    /** Switched off because of a mistake in this mod. */
    FAILED
}
