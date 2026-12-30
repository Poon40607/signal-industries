package dev.signalindustries.core.scada;

/**
 * What a terminal knows about a device at one moment.
 *
 * @param signal that the device sends or uses, or {@link #NO_SIGNAL}
 * @param isManual whether players have replaced the signal
 * @param automaticSignal what the signal would be without the manual one, or {@link #NO_SIGNAL}
 */
public record Reading(int signal, Status status, Alarm alarm, boolean isManual, int automaticSignal) {
    public static final int NO_SIGNAL = -1;
    public static final Reading MISSING = automatic(NO_SIGNAL, Status.MISSING, Alarm.NONE);

    /** Without a manual signal. */
    public static Reading automatic(int signal, Status status, Alarm alarm) {
        return new Reading(signal, status, alarm, false, signal);
    }
}
