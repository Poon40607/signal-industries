package dev.signalindustries.core.scada;

import dev.signalindustries.core.signal.AnalogSignal;

/**
 * The range in which a signal is normal, including both ends. No signal can be below 0 or above 65535,
 * so these two values mean that there is no limit on that side.
 */
public record AlarmLimits(int low, int high) {
    public static final AlarmLimits NONE = new AlarmLimits(AnalogSignal.MIN_VALUE, AnalogSignal.MAX_VALUE);

    /** About 1% of the scale. */
    static final int MARGIN = 655;

    public AlarmLimits {
        if (!areValid(low, high)) {
            throw new IllegalArgumentException("Invalid alarm limits " + low + " and " + high);
        }
    }

    public static boolean areValid(int low, int high) {
        return AnalogSignal.MIN_VALUE <= low && low < high && high <= AnalogSignal.MAX_VALUE;
    }

    /**
     * An alarm starts as soon as the signal leaves the range, but ends only when the signal is back
     * inside by a margin. Otherwise a signal that moves around its limit would cause many alarms.
     *
     * @param current the alarm until now
     */
    public Alarm check(int signal, Alarm current) {
        if (signal < low) {
            return Alarm.LOW;
        }
        if (signal > high) {
            return Alarm.HIGH;
        }
        // With close limits, a signal in the middle has to end both alarms.
        int margin = Math.min(MARGIN, (high - low) / 4);
        if (current == Alarm.LOW && low > AnalogSignal.MIN_VALUE && signal < low + margin
                || current == Alarm.HIGH && high < AnalogSignal.MAX_VALUE && signal > high - margin) {
            return current;
        }
        return Alarm.NONE;
    }
}
