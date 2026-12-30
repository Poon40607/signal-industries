package dev.signalindustries.core.sensor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TemperatureTest {
    @ParameterizedTest
    @CsvSource({"0.15, 0.0", "0.8, 17.55", "2.0, 49.95", "-0.7, -22.95"})
    void convertsBiomeTemperatures(float biome, double expected) {
        assertEquals(expected, Temperature.celsius(biome, 0, 0), 0.001);
    }

    @Test
    void nearbyBlocksHeatAndCool() {
        assertEquals(40.0, Temperature.celsius(0.15F, 2, 0), 0.001);
        assertEquals(-30.0, Temperature.celsius(0.15F, 0, 3), 0.001);
        assertEquals(10.0, Temperature.celsius(0.15F, 1, 1), 0.001);
    }

    @ParameterizedTest
    @CsvSource({"-50, 0", "0, 16384", "17.55, 22134", "150, 65535", "170, 65535", "-83, 0"})
    void signalCoversTheSensorRange(double celsius, int expected) {
        assertEquals(expected, Temperature.toSignal(celsius).value());
    }

    @ParameterizedTest
    @CsvSource({"-50", "-22.9", "0", "17.5", "50", "150"})
    void signalCanBeConvertedBack(double celsius) {
        assertEquals(celsius, Temperature.fromSignal(Temperature.toSignal(celsius)), 0.01);
    }
}
