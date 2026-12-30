package dev.signalindustries.signal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.signalindustries.core.scada.AlarmLimits;
import dev.signalindustries.core.signal.AnalogSignal;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

class SavedDeviceSettingsTest {
    private static final long FIRST = BlockPos.asLong(5, 64, 5);
    private static final long SAME_CHUNK = BlockPos.asLong(15, -60, 0);
    private static final long OTHER_CHUNK = BlockPos.asLong(-1, 64, 5);
    private static final DeviceSettings COMPLETE =
        new DeviceSettings("ถัง 1", new AlarmLimits(100, 60_000), new AnalogSignal(0));
    private static final DeviceSettings ONLY_NAME = new DeviceSettings("Pump", AlarmLimits.NONE, null);

    private final SavedDeviceSettings settings = new SavedDeviceSettings();

    private static SavedDeviceSettings load(CompoundTag tag) {
        return SavedDeviceSettings.load(tag, null);
    }

    @Test
    void savesAndLoadsEverything() {
        settings.put(FIRST, COMPLETE);
        settings.put(OTHER_CHUNK, ONLY_NAME);
        assertTrue(settings.isDirty());
        SavedDeviceSettings loaded = load(settings.save(new CompoundTag(), null));
        assertEquals(COMPLETE, loaded.get(FIRST));
        assertEquals(ONLY_NAME, loaded.get(OTHER_CHUNK));
        assertEquals(DeviceSettings.DEFAULT, loaded.get(SAME_CHUNK));
        assertFalse(loaded.isDirty());
    }

    @Test
    void countsAndSavesOnlyRealChanges() {
        settings.put(FIRST, DeviceSettings.DEFAULT);
        settings.remove(FIRST);
        assertFalse(settings.isDirty());
        assertEquals(0, settings.changes());

        settings.put(FIRST, ONLY_NAME);
        settings.put(FIRST, new DeviceSettings("Pump", AlarmLimits.NONE, null));
        assertEquals(1, settings.changes());
        settings.put(FIRST, DeviceSettings.DEFAULT);
        assertEquals(2, settings.changes());
        assertTrue(settings.save(new CompoundTag(), null).getList("devices", CompoundTag.TAG_COMPOUND).isEmpty());
    }

    @Test
    void removesLeftoversOfOneChunkOnly() {
        settings.put(FIRST, COMPLETE);
        settings.put(SAME_CHUNK, ONLY_NAME);
        settings.put(OTHER_CHUNK, ONLY_NAME);
        settings.removeInChunk(LevelSignals.chunk(FIRST), pos -> pos != FIRST);
        assertEquals(COMPLETE, settings.get(FIRST));
        assertEquals(DeviceSettings.DEFAULT, settings.get(SAME_CHUNK));
        assertEquals(ONLY_NAME, settings.get(OTHER_CHUNK));
    }

    @Test
    void ignoresImpossibleValues() {
        CompoundTag device = new CompoundTag();
        device.putLong("pos", FIRST);
        device.putString("name", "x".repeat(1000));
        device.putInt("low", 500);
        device.putInt("high", 5);
        device.putInt("manual", 70_000);
        ListTag devices = new ListTag();
        devices.add(device);
        devices.add(new CompoundTag());
        CompoundTag tag = new CompoundTag();
        tag.put("devices", devices);
        assertEquals(new DeviceSettings("x".repeat(DeviceSettings.MAX_NAME_LENGTH), AlarmLimits.NONE, null), load(tag).get(FIRST));
        assertEquals(DeviceSettings.DEFAULT, load(new CompoundTag()).get(FIRST));
    }

    @Test
    void namesAreCorrected() {
        assertEquals("a b", new DeviceSettings("  a\n \u00A7b ", AlarmLimits.NONE, null).name());
        assertEquals("ab", new DeviceSettings("a\u0000b", AlarmLimits.NONE, null).name());
        // Cutting must not leave a space at the end.
        String name = "x".repeat(DeviceSettings.MAX_NAME_LENGTH - 1);
        assertEquals(name, new DeviceSettings(name + " y", AlarmLimits.NONE, null).name());
    }
}
