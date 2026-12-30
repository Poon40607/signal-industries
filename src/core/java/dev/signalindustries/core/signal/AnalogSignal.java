package dev.signalindustries.core.signal;

/**
 * An immutable 16-bit analog signal level, from {@value #MIN_VALUE} to {@value #MAX_VALUE}.
 */
public record AnalogSignal(int value) {
    public static final int MIN_VALUE = 0;
    public static final int MAX_VALUE = 65_535;

    /** Highest vanilla redstone power level. */
    public static final int MAX_REDSTONE = 15;

    /** 65535 is an exact multiple of 15, so every redstone level maps to a whole number of units. */
    private static final int UNITS_PER_REDSTONE_LEVEL = MAX_VALUE / MAX_REDSTONE;

    public AnalogSignal {
        if (value < MIN_VALUE || value > MAX_VALUE) {
            throw new IllegalArgumentException(
                "Analog value must be in [" + MIN_VALUE + ", " + MAX_VALUE + "], got " + value);
        }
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
}
