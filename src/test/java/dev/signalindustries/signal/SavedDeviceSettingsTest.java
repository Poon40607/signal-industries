package dev.signalindustries.signal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.signalindustries.core.scada.AlarmLimits;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.core.signal.LossReaction;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

class SavedDeviceSettingsTest {
    private static final long FIRST = BlockPos.asLong(5, 64, 5);
    private static final long SAME_CHUNK = BlockPos.asLong(15, -60, 0);
    private static final long OTHER_CHUNK = BlockPos.asLong(-1, 64, 5);
    private static final DeviceSettings COMPLETE =
        new DeviceSettings("ถัง 1", new AlarmLimits(100, 60_000), LossReaction.FULL, new AnalogSignal(0));
    private static final DeviceSettings ONLY_NAME = new DeviceSettings("Pump", AlarmLimits.NONE, LossReaction.OFF, null);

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
        settings.put(FIRST, new DeviceSettings("Pump", AlarmLimits.NONE, LossReaction.OFF, null));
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
    void keepsLastSignals() {
        DeviceSettings keep = new DeviceSettings("", AlarmLimits.NONE, LossReaction.KEEP, null);
        settings.put(FIRST, keep);
        settings.put(SAME_CHUNK, keep);
        settings.put(OTHER_CHUNK, keep);
        int changes = settings.changes();
        settings.setLastSignal(FIRST, new AnalogSignal(1234));
        settings.setLastSignal(SAME_CHUNK, AnalogSignal.ZERO);
        // The terminals do not have to send anything because of this.
        assertEquals(changes, settings.changes());

        SavedDeviceSettings loaded = load(settings.save(new CompoundTag(), null));
        assertEquals(keep, loaded.get(FIRST));
        assertEquals(new AnalogSignal(1234), loaded.lastSignal(FIRST));
        assertEquals(AnalogSignal.ZERO, loaded.lastSignal(SAME_CHUNK));
        assertNull(loaded.lastSignal(OTHER_CHUNK));
        assertFalse(loaded.isDirty());

        loaded.setLastSignal(FIRST, new AnalogSignal(1234));
        loaded.setLastSignal(OTHER_CHUNK, null);
        assertFalse(loaded.isDirty());
        loaded.setLastSignal(FIRST, null);
        assertTrue(loaded.isDirty());
        assertNull(loaded.lastSignal(FIRST));
    }

    @Test
    void aRemovedDeviceLosesItsLastSignal() {
        DeviceSettings keep = new DeviceSettings("", AlarmLimits.NONE, LossReaction.KEEP, null);
        settings.put(FIRST, keep);
        settings.put(SAME_CHUNK, keep);
        settings.setLastSignal(FIRST, AnalogSignal.FULL);
        settings.setLastSignal(SAME_CHUNK, AnalogSignal.FULL);
        settings.remove(FIRST);
        assertNull(settings.lastSignal(FIRST));
        assertEquals(AnalogSignal.FULL, settings.lastSignal(SAME_CHUNK));
    }

    /** As the previous version of the mod has saved it. */
    @Test
    void loadsVersion1() {
        CompoundTag device = new CompoundTag();
        device.putLong("pos", FIRST);
        device.putString("name", "Pump");
        device.putInt("low", 100);
        device.putInt("high", 60_000);
        device.putInt("manual", 7);
        ListTag devices = new ListTag();
        devices.add(device);
        CompoundTag tag = new CompoundTag();
        tag.putInt("version", 1);
        tag.put("devices", devices);
        assertEquals(new DeviceSettings("Pump", new AlarmLimits(100, 60_000), LossReaction.OFF, new AnalogSignal(7)),
            load(tag).get(FIRST));
    }

    @Test
    void ignoresImpossibleValues() {
        CompoundTag device = new CompoundTag();
        device.putLong("pos", FIRST);
        device.putString("name", "x".repeat(1000));
        device.putInt("low", 500);
        device.putInt("high", 5);
        device.putInt("manual", 70_000);
        device.putInt("last", -5);
        device.putString("without_signal", "EXPLODE");
        ListTag devices = new ListTag();
        devices.add(device);
        devices.add(new CompoundTag());
        CompoundTag tag = new CompoundTag();
        tag.put("devices", devices);
        assertEquals(new DeviceSettings("x".repeat(DeviceSettings.MAX_NAME_LENGTH), AlarmLimits.NONE, LossReaction.OFF, null), load(tag).get(FIRST));
        assertNull(load(tag).lastSignal(FIRST));
        assertEquals(DeviceSettings.DEFAULT, load(new CompoundTag()).get(FIRST));
    }

    @Test
    void namesAreCorrected() {
        assertEquals("a b", new DeviceSettings("  a\n \u00A7b ", AlarmLimits.NONE, LossReaction.OFF, null).name());
        assertEquals("ab", new DeviceSettings("a\u0000b", AlarmLimits.NONE, LossReaction.OFF, null).name());
        // Cutting must not leave a space at the end.
        String name = "x".repeat(DeviceSettings.MAX_NAME_LENGTH - 1);
        assertEquals(name, new DeviceSettings(name + " y", AlarmLimits.NONE, LossReaction.OFF, null).name());
    }
}
