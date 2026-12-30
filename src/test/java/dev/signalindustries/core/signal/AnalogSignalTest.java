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

    @ParameterizedTest
    @CsvSource({"0, 0", "1, 1", "4369, 1", "4370, 2", "61166, 14", "61167, 15", "65535, 15"})
    void roundsUpToRedstoneSoThatOnlyZeroIsOff(int value, int expected) {
        assertEquals(expected, new AnalogSignal(value).toRedstone());
    }

    @Test
    void redstoneSurvivesARoundTrip() {
        for (int level = 0; level <= AnalogSignal.MAX_REDSTONE; level++) {
            assertEquals(level, AnalogSignal.fromRedstone(level).toRedstone());
        }
    }

    @ParameterizedTest
    @CsvSource({"0, false", "32767, false", "32768, true", "65535, true"})
    void readsAsDigitalFromHalfRangeUp(int value, boolean on) {
        assertEquals(on, new AnalogSignal(value).isOn());
    }

    @Test
    void digitalSignalsUseTheEndsOfTheRange() {
        assertEquals(0, AnalogSignal.digital(false).value());
        assertEquals(65_535, AnalogSignal.digital(true).value());
    }

    @ParameterizedTest
    @CsvSource({"0, 1296000, 0", "1, 1296000, 1", "648000, 1296000, 32767", "1295999, 1296000, 65534",
        "1296000, 1296000, 65535", "0, 1, 0", "1, 1, 65535", "1, 2, 1"})
    void fractionsReachTheEndsOnlyWhenEmptyOrFull(long amount, long capacity, int expected) {
        assertEquals(expected, AnalogSignal.ofFraction(amount, capacity).value());
    }

    @Test
    void fractionsNeverDecreaseAndStayWithinOneUnitOfTheExactValue() {
        long capacity = 1_296_000;
        int previous = 0;
        for (long amount = 0; amount <= capacity; amount++) {
            int value = AnalogSignal.ofFraction(amount, capacity).value();
            if (value < previous || Math.abs(value - amount * 65_535.0 / capacity) > 1.0) {
                throw new AssertionError(amount + " gives " + value + " after " + previous);
            }
            previous = value;
        }
    }

    @ParameterizedTest
    @CsvSource({"-1, 10", "11, 10"})
    void rejectsImpossibleFractions(long amount, long capacity) {
        assertThrows(IllegalArgumentException.class, () -> AnalogSignal.ofFraction(amount, capacity));
    }

    @ParameterizedTest
    @CsvSource({"-50, 0", "50, 32768", "150, 65535", "-1000, 0", "1000, 65535"})
    void measurementsStopAtTheEndsOfTheirRange(double value, int expected) {
        assertEquals(expected, AnalogSignal.ofMeasurement(value, -50, 150).value());
    }

    @Test
    void measurementsCanBeCalculatedBack() {
        for (int millibuckets = 0; millibuckets <= 16_000; millibuckets++) {
            assertEquals(millibuckets, Math.round(AnalogSignal.ofMeasurement(millibuckets, 0, 16_000).toMeasurement(0, 16_000)));
            // As the tank measures it, in droplets.
            assertEquals(millibuckets, Math.round(AnalogSignal.ofFraction(millibuckets * 81L, 16 * 81_000).toMeasurement(0, 16_000)));
        }
        assertEquals(-50, AnalogSignal.ZERO.toMeasurement(-50, 150));
        assertEquals(150, AnalogSignal.FULL.toMeasurement(-50, 150));
    }

    @ParameterizedTest
    @CsvSource({"0, 0", "1, 1", "16, 1", "17, 2", "32768, 2026", "65534, 4050", "65535, 4050"})
    void scalesUpToALimitSoThatOnlyZeroGivesZero(int value, long expected) {
        assertEquals(expected, new AnalogSignal(value).scaleTo(4050));
    }
}
