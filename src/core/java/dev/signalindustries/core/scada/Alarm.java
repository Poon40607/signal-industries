package dev.signalindustries.core.scada;

/** Why a device needs attention. The order is part of saved worlds and of the network protocol. */
public enum Alarm {
    NONE,
    /** The signal is below its lower limit. */
    LOW,
    /** The signal is above its upper limit. */
    HIGH,
    /** The program of a controller does not run, because of a mistake or a fault. */
    STOPPED,
    /** A machine or a program has lost its signal. */
    NO_SIGNAL,
    /** A device that has a name or is on a dashboard is gone, or its cable is cut. */
    NOT_CONNECTED,
    /** See {@link Status#FAILED}. */
    FAILED
}
