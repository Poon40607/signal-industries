package dev.signalindustries.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.signalindustries.core.scada.AlarmLimits;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.core.signal.LossReaction;
import dev.signalindustries.network.TerminalUpdatePayload.ChangedDevice;
import dev.signalindustries.network.TerminalUpdatePayload.Device;
import dev.signalindustries.network.TerminalUpdatePayload.Plant;
import dev.signalindustries.signal.DeviceSettings;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** An open terminal hears only about differences. One that these comparisons overlook would never reach the player. */
class TerminalUpdatePayloadTest {
    // The mod registers the packet when it starts. Its parts cannot be loaded before it.
    static {
        assertNotNull(TerminalUpdatePayload.CODEC);
    }

    private static final Device PUMP = device(1, "", 0, 65_535, LossReaction.OFF);
    private static final Device TANK = device(2, "Tank", 100, 200, LossReaction.KEEP);
    private static final Device LAMP = device(3, "Lamp", 0, 65_535, LossReaction.FULL);
    private static final Plant PLANT = new Plant(false, false, List.of(PUMP, TANK), 2, List.of(1L));

    /** Without its type, which does not matter here. */
    private static Device device(long pos, String name, int low, int high, LossReaction lossReaction) {
        return new Device(pos, null, name, low, high, lossReaction);
    }

    private static Plant plant(Device... devices) {
        return new Plant(false, false, List.of(devices), 2, List.of(1L));
    }

    static List<Device> tanksWithOneNewSetting() {
        return List.of(
            device(2, "Tank 2", 100, 200, LossReaction.KEEP),
            device(2, "Tank", 101, 200, LossReaction.KEEP),
            device(2, "Tank", 100, 201, LossReaction.KEEP),
            device(2, "Tank", 100, 200, LossReaction.FULL));
    }

    static List<Plant> otherLists() {
        return List.of(
            new Plant(true, false, List.of(PUMP, TANK), 2, List.of(1L)),
            new Plant(false, true, List.of(PUMP, TANK), 2, List.of(1L)),
            new Plant(false, false, List.of(PUMP, TANK), 1, List.of(1L)),
            new Plant(false, false, List.of(PUMP, TANK), 2, List.of(2L)),
            new Plant(false, false, List.of(PUMP, TANK), 2, List.of()),
            plant(PUMP),
            plant(PUMP, TANK, LAMP),
            plant(TANK, PUMP),
            plant(PUMP, LAMP));
    }

    @ParameterizedTest
    @MethodSource("tanksWithOneNewSetting")
    void everySettingCounts(Device changed) {
        DeviceSettings settings = new DeviceSettings(changed.name(), new AlarmLimits(changed.low(), changed.high()), changed.lossReaction(), null);
        assertFalse(TANK.has(settings));
        assertTrue(changed.has(settings));
    }

    /** It is part of the readings. */
    @Test
    void aManualSignalIsNoSetting() {
        assertTrue(TANK.has(new DeviceSettings("Tank", new AlarmLimits(100, 200), LossReaction.KEEP, new AnalogSignal(7))));
    }

    @ParameterizedTest
    @MethodSource("otherLists")
    void anotherListIsRecognized(Plant other) {
        assertFalse(PLANT.hasSameList(other));
        assertFalse(other.hasSameList(PLANT));
    }

    @ParameterizedTest
    @MethodSource("tanksWithOneNewSetting")
    void onlyTheChangedDeviceIsSent(Device changed) {
        Plant now = plant(PUMP, changed);
        assertTrue(now.hasSameList(PLANT));
        assertEquals(List.of(new ChangedDevice(1, changed)), now.changesSince(PLANT));
        assertEquals(now, PLANT.with(now.changesSince(PLANT)));
    }

    @Test
    void severalDevicesCanChangeAtOnce() {
        Plant now = plant(device(1, "Pump", 0, 65_535, LossReaction.OFF), device(2, "", 0, 65_535, LossReaction.OFF));
        assertEquals(2, now.changesSince(PLANT).size());
        assertEquals(now, PLANT.with(now.changesSince(PLANT)));
        assertEquals(List.of(), PLANT.changesSince(PLANT));
    }
}
