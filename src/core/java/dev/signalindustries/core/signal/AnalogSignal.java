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
        if (value < MIN_VALUE || value > MAX_VALUE) {
            throw new IllegalArgumentException(
                "Analog value must be in [" + MIN_VALUE + ", " + MAX_VALUE + "], got " + value);
        }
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
