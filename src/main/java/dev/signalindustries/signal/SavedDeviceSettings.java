package dev.signalindustries.signal;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.core.scada.AlarmLimits;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.core.signal.LossReaction;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Objects;
import java.util.function.LongPredicate;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

/**
 * The settings of all devices in one dimension, by position. They are not in the blocks, because most
 * devices have no block entity, and not in the terminals, because manual signals have to stay when a
 * terminal is removed or its chunk is not loaded.
 */
final class SavedDeviceSettings extends SavedData {
    private static final String FILE_NAME = SignalIndustries.MOD_ID + "_devices";
    /** Saved with the settings, so that a later version of the mod can convert older ones. */
    private static final int DATA_VERSION = 2;

    /** Chunk position to block position to settings. Contains only settings that differ from the defaults. */
    private final Long2ObjectMap<Long2ObjectMap<DeviceSettings>> chunks = new Long2ObjectOpenHashMap<>();
    /** By position. Only of devices that go on with their last signal, and only as new as the last save. */
    private final Long2ObjectMap<AnalogSignal> lastSignals = new Long2ObjectOpenHashMap<>();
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

    /** Null if it is not known. */
    @Nullable
    AnalogSignal lastSignal(long pos) {
        return lastSignals.get(pos);
    }

    /** Does not count as a change of the settings. */
    void setLastSignal(long pos, @Nullable AnalogSignal signal) {
        AnalogSignal before = signal == null ? lastSignals.remove(pos) : lastSignals.put(pos, signal);
        if (!Objects.equals(before, signal)) {
            setDirty();
        }
    }

    void remove(long pos) {
        removeInChunk(LevelSignals.chunk(pos), other -> other == pos);
    }

    void removeInChunk(long chunk, LongPredicate filter) {
        Long2ObjectMap<DeviceSettings> settings = chunks.get(chunk);
        if (settings != null && settings.keySet().removeIf(filter)) {
            lastSignals.keySet().removeIf((long pos) -> chunk == LevelSignals.chunk(pos) && filter.test(pos));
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
            device.putString("without_signal", settings.lossReaction().name());
            AnalogSignal lastSignal = lastSignal(pos);
            if (lastSignal != null) {
                device.putInt("last", lastSignal.value());
            }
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
            long pos = device.getLong("pos");
            loaded.put(pos, new DeviceSettings(
                device.getString("name"),
                AlarmLimits.areValid(low, high) ? new AlarmLimits(low, high) : AlarmLimits.NONE,
                lossReaction(device.getString("without_signal")), signal(device, "manual")));
            loaded.setLastSignal(pos, signal(device, "last"));
        }
        loaded.setDirty(false);
        return loaded;
    }

    /** Version 1 did not have this setting. Machines without a signal were off. */
    private static LossReaction lossReaction(String name) {
        for (LossReaction reaction : LossReaction.values()) {
            if (reaction.name().equals(name)) {
                return reaction;
            }
        }
        return LossReaction.OFF;
    }

    @Nullable
    private static AnalogSignal signal(CompoundTag device, String key) {
        int value = device.contains(key, Tag.TAG_INT) ? device.getInt(key) : -1;
        return AnalogSignal.isValid(value) ? new AnalogSignal(value) : null;
    }
}
