package dev.signalindustries.core.signal;

/**
 * An immutable 16-bit analog signal level, from {@value #MIN_VALUE} to {@value #MAX_VALUE}.
 *
 * <p>Digital signals use the same range: off is 0, on is 65535, and anything from
 * {@value #DIGITAL_THRESHOLD} up reads as on.
 */
public record AnalogSignal(int value) {
    public static final int MIN_VALUE = 0;
    public static final int MAX_VALUE = 65_535;
    public static final int DIGITAL_THRESHOLD = 32_768;

    /** Highest vanilla redstone power level. */
    public static final int MAX_REDSTONE = 15;

    public static final AnalogSignal ZERO = new AnalogSignal(MIN_VALUE);
    public static final AnalogSignal FULL = new AnalogSignal(MAX_VALUE);

    /** 65535 is an exact multiple of 15, so every redstone level maps to a whole number of units. */
    private static final int UNITS_PER_REDSTONE_LEVEL = MAX_VALUE / MAX_REDSTONE;

    public AnalogSignal {
        if (!isValid(value)) {
            throw new IllegalArgumentException(
                "Analog value must be in [" + MIN_VALUE + ", " + MAX_VALUE + "], got " + value);
        }
    }

    public static boolean isValid(int value) {
        return value >= MIN_VALUE && value <= MAX_VALUE;
    }

    public static AnalogSignal digital(boolean on) {
        return on ? FULL : ZERO;
    }

    /**
     * Scales a vanilla redstone level onto the full analog range: 0 maps to 0 and 15 maps to 65535.
     *
     * @throws IllegalArgumentException if {@code level} is outside [0, 15]
     */
    public static AnalogSignal fromRedstone(int level) {
        if (level < 0 || level > MAX_REDSTONE) {
            throw new IllegalArgumentException(
                "Redstone level must be in [0, " + MAX_REDSTONE + "], got " + level);
        }
        return new AnalogSignal(level * UNITS_PER_REDSTONE_LEVEL);
    }

    /**
     * Expresses how full something is. Only empty maps to 0 and only full maps to 65535, so that both
     * ends can be detected exactly.
     */
    public static AnalogSignal ofFraction(long amount, long capacity) {
        if (amount < 0 || amount > capacity) {
            throw new IllegalArgumentException("Amount must be in [0, " + capacity + "], got " + amount);
        }
        if (amount == 0) {
            return ZERO;
        }
        if (amount == capacity) {
            return FULL;
        }
        // Here the capacity is at least 2. The remaining amounts share the values from 1 to 65534.
        return new AnalogSignal((int) (1 + (amount - 1) * (MAX_VALUE - 1) / (capacity - 1)));
    }

    /** Maps a measurement onto the full range. Values outside [min, max] stop at the ends. */
    public static AnalogSignal ofMeasurement(double value, double min, double max) {
        double fraction = Math.clamp((value - min) / (max - min), 0.0, 1.0);
        return new AnalogSignal((int) Math.round(fraction * MAX_VALUE));
    }

    /** Reverses {@link #ofMeasurement}, except for rounding. */
    public double toMeasurement(double min, double max) {
        return min + value * (max - min) / MAX_VALUE;
    }

    /** Scales this signal to [0, max]. Rounds up, so that only a signal of exactly 0 gives 0. */
    public long scaleTo(long max) {
        return Math.ceilDiv(value * max, MAX_VALUE);
    }

    /** Rounds up, so that only a signal of exactly 0 turns redstone off. Reverses {@link #fromRedstone}. */
    public int toRedstone() {
        return Math.ceilDiv(value, UNITS_PER_REDSTONE_LEVEL);
    }

    public boolean isOn() {
        return value >= DIGITAL_THRESHOLD;
    }

    public AnalogSignal max(AnalogSignal other) {
        return other.value > value ? other : this;
    }
}
