package dev.signalindustries.core.scada;

/**
 * What a terminal knows about a device at one moment.
 *
 * @param signal that the device sends or uses, or {@link #NO_SIGNAL}
 * @param automaticSignal the signal without the manual one, or {@link #NO_SIGNAL} if there is no manual one
 */
public record Reading(int signal, Status status, Alarm alarm, int automaticSignal) {
    public static final int NO_SIGNAL = -1;
    public static final Reading MISSING = new Reading(NO_SIGNAL, Status.MISSING, Alarm.NONE, NO_SIGNAL);

    public boolean isManual() {
        return automaticSignal != NO_SIGNAL;
    }
}
