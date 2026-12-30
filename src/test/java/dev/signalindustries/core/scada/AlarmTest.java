package dev.signalindustries.core.scada;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.signalindustries.core.scada.AlarmHistory.Entry;
import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AlarmTest {
    @ParameterizedTest
    @CsvSource(textBlock = """
        # low, high, signal, until now, expected
        10000, 50000, 10000, NONE, NONE
        10000, 50000, 9999, NONE, LOW
        10000, 50000, 50000, NONE, NONE
        10000, 50000, 50001, NONE, HIGH
        # An alarm ends only inside the margin.
        10000, 50000, 10654, LOW, LOW
        10000, 50000, 10655, LOW, NONE
        10000, 50000, 49346, HIGH, HIGH
        10000, 50000, 49345, HIGH, NONE
        # One alarm can follow the other directly.
        10000, 50000, 60000, LOW, HIGH
        10000, 50000, 0, HIGH, LOW
        # Close limits have a smaller margin.
        100, 500, 199, LOW, LOW
        100, 500, 200, LOW, NONE
        100, 500, 401, HIGH, HIGH
        100, 500, 400, HIGH, NONE
        100, 101, 100, LOW, NONE
        100, 101, 101, HIGH, NONE
        # The ends of the scale are no limits, also right after a limit was removed.
        0, 65535, 0, NONE, NONE
        0, 65535, 65535, NONE, NONE
        0, 65535, 0, LOW, NONE
        0, 65535, 65535, HIGH, NONE
        """)
    void comparesTheSignalWithTheLimits(int low, int high, int signal, Alarm current, Alarm expected) {
        assertEquals(expected, new AlarmLimits(low, high).check(signal, current));
    }

    @Test
    void refusesImpossibleLimits() {
        assertThrows(IllegalArgumentException.class, () -> new AlarmLimits(5, 5));
        assertThrows(IllegalArgumentException.class, () -> new AlarmLimits(6, 5));
        assertThrows(IllegalArgumentException.class, () -> new AlarmLimits(-1, 5));
        assertThrows(IllegalArgumentException.class, () -> new AlarmLimits(5, 65536));
    }

    private final AlarmHistory history = new AlarmHistory();

    private void start(long device, Alarm alarm, long time) {
        history.start(device, "type", "name " + device, alarm, 5, time);
    }

    private static Entry entry(long device, Alarm alarm, long start, long end) {
        return new Entry(device, "type", "name " + device, alarm, 5, start, end);
    }

    @Test
    void remembersWhenAlarmsStartedAndEnded() {
        start(1, Alarm.LOW, 10);
        start(2, Alarm.HIGH, 20);
        history.end(1, 30);
        history.end(3, 30);
        assertEquals(List.of(entry(1, Alarm.LOW, 10, 30), entry(2, Alarm.HIGH, 20, Entry.ACTIVE)), history.entries());
        assertEquals(Alarm.NONE, history.active(1));
        assertEquals(Alarm.HIGH, history.active(2));
        assertEquals(Set.of(2L), history.devicesWithActiveAlarm());
    }

    @Test
    void anotherAlarmOfADeviceEndsTheFirst() {
        start(1, Alarm.LOW, 10);
        start(1, Alarm.HIGH, 20);
        assertEquals(List.of(entry(1, Alarm.LOW, 10, 20), entry(1, Alarm.HIGH, 20, Entry.ACTIVE)), history.entries());
        assertEquals(Alarm.HIGH, history.active(1));
    }

    @Test
    void forgetsTheOldestButKnowsWhatIsActive() {
        start(0, Alarm.LOW, 0);
        for (int i = 1; i <= AlarmHistory.MAX_ENTRIES; i++) {
            start(i, Alarm.LOW, i);
        }
        assertEquals(LongStream.rangeClosed(1, AlarmHistory.MAX_ENTRIES).boxed().toList(),
            history.entries().stream().map(Entry::device).toList());
        assertEquals(Alarm.LOW, history.active(0));
        history.end(0, 200);
        assertEquals(Alarm.NONE, history.active(0));
        assertTrue(history.entries().stream().allMatch(Entry::isActive));
    }

    @Test
    void continuesFromSavedEntries() {
        history.restore(entry(1, Alarm.LOW, 10, 20));
        history.restore(entry(1, Alarm.HIGH, 30, Entry.ACTIVE));
        assertEquals(Alarm.HIGH, history.active(1));
        history.end(1, 40);
        assertEquals(List.of(entry(1, Alarm.LOW, 10, 20), entry(1, Alarm.HIGH, 30, 40)), history.entries());
    }

    @Test
    void acceptsDamagedEntries() {
        history.restore(entry(1, Alarm.LOW, 10, Entry.ACTIVE));
        history.restore(entry(1, Alarm.HIGH, 30, Entry.ACTIVE));
        assertEquals(List.of(entry(1, Alarm.LOW, 10, 30), entry(1, Alarm.HIGH, 30, Entry.ACTIVE)), history.entries());
        history.end(1, 40);
        assertTrue(history.devicesWithActiveAlarm().isEmpty());
    }
}
