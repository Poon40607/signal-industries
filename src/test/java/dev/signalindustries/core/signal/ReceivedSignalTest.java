package dev.signalindustries.core.signal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ReceivedSignalTest {
    private static final AnalogSignal VALUE = new AnalogSignal(700);

    private ReceivedSignal signal = new ReceivedSignal();

    @Test
    void aNewDeviceExpectsItsSignalForASecond() {
        assertEquals(20, updatesUntilLost());
        assertEquals(AnalogSignal.ZERO, signal.lastValue());
        assertFalse(signal.isExpected());
    }

    @Test
    void aLoadedDeviceExpectsItsSignalForFiveSeconds() {
        signal = ReceivedSignal.afterLoading(VALUE);
        assertTrue(signal.isExpected());
        assertEquals(100, updatesUntilLost());
        assertEquals(VALUE, signal.lastValue());
    }

    @Test
    void aSignalThatDisappearsIsKeptForASecond() {
        assertFalse(signal.update(VALUE), "a signal that is there needs no timer");
        assertFalse(signal.isExpected());
        assertEquals(20, updatesUntilLost());
        assertEquals(VALUE, signal.lastValue());
    }

    @Test
    void aShortGapChangesNothingAndTheTimeStartsAgain() {
        signal.update(VALUE);
        for (int gap = 0; gap < 5; gap++) {
            for (int i = 0; i < 15; i++) {
                assertTrue(signal.update(null));
            }
            assertFalse(signal.isExpected());
            signal.update(VALUE);
        }
        assertEquals(20, updatesUntilLost());
    }

    @Test
    void aLostSignalReturnsAtOnce() {
        updatesUntilLost();
        assertFalse(signal.update(null), "nothing changes any more");
        signal.update(VALUE);
        assertFalse(signal.isLost());
        assertEquals(VALUE, signal.lastValue());
    }

    @Test
    void aLostSignalCanBeExpectedAgain() {
        signal = ReceivedSignal.lost(VALUE);
        assertTrue(signal.isLost());
        signal.expectAgain();
        assertFalse(signal.isLost());
        assertFalse(signal.isExpected(), "the last value is known, so there is no need to wait");
        assertEquals(20, updatesUntilLost());

        signal = new ReceivedSignal();
        updatesUntilLost();
        signal.expectAgain();
        assertTrue(signal.isExpected());
        assertEquals(20, updatesUntilLost());
    }

    /** Only a lost signal gets more time. */
    @Test
    void expectingAPresentSignalChangesNothing() {
        signal.update(VALUE);
        signal.update(null);
        signal.expectAgain();
        assertEquals(19, updatesUntilLost());
    }

    /** How long it is still valid. */
    private int updatesUntilLost() {
        int updates = 0;
        while (signal.update(null)) {
            updates++;
            assertFalse(signal.isLost());
        }
        assertTrue(signal.isLost());
        return updates;
    }
}
