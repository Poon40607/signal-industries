package dev.signalindustries.core.signal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class AnalogSignalTest {
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 32_768, 65_534, 65_535})
    void acceptsTheFullUnsigned16BitRange(int value) {
        assertEquals(value, new AnalogSignal(value).value());
    }

    @ParameterizedTest
    @ValueSource(ints = {Integer.MIN_VALUE, -1, 65_536, Integer.MAX_VALUE})
    void rejectsValuesOutsideTheRange(int value) {
        assertThrows(IllegalArgumentException.class, () -> new AnalogSignal(value));
    }

    @ParameterizedTest
    @CsvSource({"0, 0", "1, 4369", "8, 34952", "14, 61166", "15, 65535"})
    void scalesRedstoneOntoTheAnalogRange(int level, int expected) {
        assertEquals(expected, AnalogSignal.fromRedstone(level).value());
    }

    @Test
    void redstoneLevelsAreEvenlySpaced() {
        for (int level = 1; level <= AnalogSignal.MAX_REDSTONE; level++) {
            assertEquals(4369,
                AnalogSignal.fromRedstone(level).value() - AnalogSignal.fromRedstone(level - 1).value());
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 16})
    void rejectsInvalidRedstoneLevels(int level) {
        assertThrows(IllegalArgumentException.class, () -> AnalogSignal.fromRedstone(level));
    }
}
