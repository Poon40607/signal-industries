package dev.signalindustries.signal;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.core.scada.AlarmLimits;
import dev.signalindustries.core.signal.AnalogSignal;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.function.LongPredicate;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * The settings of all devices in one dimension, by position. They are not in the blocks, because most
 * devices have no block entity, and not in the terminals, because manual signals have to stay when a
 * terminal is removed or its chunk is not loaded.
 */
final class SavedDeviceSettings extends SavedData {
    private static final String FILE_NAME = SignalIndustries.MOD_ID + "_devices";
    /** Saved with the settings, so that a later version of the mod can convert older ones. */
    private static final int DATA_VERSION = 1;

    /** Chunk position to block position to settings. Contains only settings that differ from the defaults. */
    private final Long2ObjectMap<Long2ObjectMap<DeviceSettings>> chunks = new Long2ObjectOpenHashMap<>();
    private int changes;

    static SavedDeviceSettings of(ServerLevel level) {
        // Fabric allows null for data that Minecraft's own converters do not know.
        return level.getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(SavedDeviceSettings::new, SavedDeviceSettings::load, null), FILE_NAME);
    }

    DeviceSettings get(long pos) {
        Long2ObjectMap<DeviceSettings> settings = chunks.get(LevelSignals.chunk(pos));
        return settings == null ? DeviceSettings.DEFAULT : settings.getOrDefault(pos, DeviceSettings.DEFAULT);
    }

    void put(long pos, DeviceSettings settings) {
        if (settings.equals(DeviceSettings.DEFAULT)) {
            remove(pos);
        } else if (!settings.equals(chunks.computeIfAbsent(LevelSignals.chunk(pos), key -> new Long2ObjectOpenHashMap<>())
                .put(pos, settings))) {
            changed();
        }
    }

    private void changed() {
        changes++;
        setDirty();
    }

    int changes() {
        return changes;
    }

    void remove(long pos) {
        removeInChunk(LevelSignals.chunk(pos), other -> other == pos);
    }

    void removeInChunk(long chunk, LongPredicate filter) {
        Long2ObjectMap<DeviceSettings> settings = chunks.get(chunk);
        if (settings != null && settings.keySet().removeIf(filter)) {
            changed();
            if (settings.isEmpty()) {
                chunks.remove(chunk);
            }
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag devices = new ListTag();
        chunks.values().forEach(chunk -> chunk.forEach((pos, settings) -> {
            CompoundTag device = new CompoundTag();
            device.putLong("pos", pos);
            device.putString("name", settings.name());
            device.putInt("low", settings.limits().low());
            device.putInt("high", settings.limits().high());
            if (settings.manualSignal() != null) {
                device.putInt("manual", settings.manualSignal().value());
            }
            devices.add(device);
        }));
        tag.putInt("version", DATA_VERSION);
        tag.put("devices", devices);
        return tag;
    }

    /** Damaged files can contain anything, so impossible values are ignored. */
    static SavedDeviceSettings load(CompoundTag tag, HolderLookup.Provider registries) {
        SavedDeviceSettings loaded = new SavedDeviceSettings();
        for (Tag element : tag.getList("devices", Tag.TAG_COMPOUND)) {
            CompoundTag device = (CompoundTag) element;
            int low = device.getInt("low");
            int high = device.getInt("high");
            int manual = device.contains("manual", Tag.TAG_INT) ? device.getInt("manual") : -1;
            loaded.put(device.getLong("pos"), new DeviceSettings(
                device.getString("name"),
                AlarmLimits.areValid(low, high) ? new AlarmLimits(low, high) : AlarmLimits.NONE,
                AnalogSignal.isValid(manual) ? new AnalogSignal(manual) : null));
        }
        loaded.setDirty(false);
        return loaded;
    }
}
