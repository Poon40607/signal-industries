package dev.signalindustries.signal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.signalindustries.core.signal.LossReaction;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DeviceChangeTest {
    private static final DeviceChange EVERYTHING = change("Pump", 5, 70, LossReaction.KEEP, true);

    private static DeviceChange change(String name, Integer low, Integer high, LossReaction lossReaction, Boolean onDashboard) {
        return new DeviceChange(Optional.ofNullable(name), Optional.ofNullable(low), Optional.ofNullable(high),
            Optional.ofNullable(lossReaction), Optional.ofNullable(onDashboard));
    }

    @Test
    void onlyTheDashboardBelongsToTheTerminal() {
        assertFalse(DeviceChange.NOTHING.changesDevice());
        assertFalse(change(null, null, null, null, true).changesDevice());
        assertTrue(change("", null, null, null, null).changesDevice());
        assertTrue(change(null, 0, null, null, null).changesDevice());
        assertTrue(change(null, null, 0, null, null).changesDevice());
        assertTrue(change(null, null, null, LossReaction.OFF, null).changesDevice());
    }

    @Test
    void whatIsSavedIsNoChangeAnyMore() {
        assertTrue(EVERYTHING.without(EVERYTHING).isEmpty());
        assertEquals(EVERYTHING, EVERYTHING.without(DeviceChange.NOTHING));
        assertTrue(DeviceChange.NOTHING.without(EVERYTHING).isEmpty());
        assertEquals(change("Pump", null, null, null, true),
            EVERYTHING.without(change(null, 5, 70, LossReaction.KEEP, null)));
        // The player has gone on typing after saving.
        assertEquals(change("Pump", 5, 70, LossReaction.KEEP, true),
            EVERYTHING.without(change("Pum", 6, 7, LossReaction.OFF, false)));
    }
}
