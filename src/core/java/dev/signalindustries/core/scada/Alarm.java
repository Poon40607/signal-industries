package dev.signalindustries.core.scada;

/** Why a device needs attention. The order is part of saved worlds and of the network protocol. */
public enum Alarm {
    NONE,
    /** The signal is below its lower limit. */
    LOW,
    /** The signal is above its upper limit. */
    HIGH,
    /** The program of a controller does not run, because of a mistake or a fault. */
    STOPPED
}
