package dev.signalindustries.core.sensor;

import dev.signalindustries.core.signal.AnalogSignal;

/** Turns Minecraft's unitless biome temperature into degrees Celsius and into a signal. */
public final class Temperature {
    /** Limits of the sensor in degrees Celsius. Beyond them the signal stays at 0 or 65535. */
    public static final double MIN = -50.0;
    public static final double MAX = 150.0;

    /** Below this biome temperature Minecraft lets it snow instead of rain, so it stands for 0 degrees. */
    private static final double FREEZING = 0.15;
    /** Puts a desert, which has biome temperature 2.0, at 50 degrees. */
    private static final double DEGREES_PER_UNIT = 27.0;
    private static final double DEGREES_PER_HEAT_SOURCE = 20.0;
    private static final double DEGREES_PER_COLD_SOURCE = -10.0;

    private Temperature() {
    }

    /** @param heatSources number of hot blocks that touch the sensor, and likewise for cold ones */
    public static double celsius(float biomeTemperature, int heatSources, int coldSources) {
        return (biomeTemperature - FREEZING) * DEGREES_PER_UNIT
            + heatSources * DEGREES_PER_HEAT_SOURCE
            + coldSources * DEGREES_PER_COLD_SOURCE;
    }

    public static AnalogSignal toSignal(double celsius) {
        return AnalogSignal.ofMeasurement(celsius, MIN, MAX);
    }

    /** In degrees Celsius. */
    public static double fromSignal(AnalogSignal signal) {
        return signal.toMeasurement(MIN, MAX);
    }
}
