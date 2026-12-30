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
    /** The device is on the dashboard, but there is no connection to it at the moment. */
    MISSING
}
