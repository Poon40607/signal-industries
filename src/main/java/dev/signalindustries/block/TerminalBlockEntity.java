package dev.signalindustries.block;

import dev.signalindustries.core.scada.Alarm;
import dev.signalindustries.core.scada.AlarmHistory;
import dev.signalindustries.core.scada.AlarmLimits;
import dev.signalindustries.core.scada.PlantSearch;
import dev.signalindustries.core.scada.Reading;
import dev.signalindustries.core.scada.Status;
import dev.signalindustries.core.scada.Trend;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.menu.TerminalMenu;
import dev.signalindustries.registry.ModBlockEntities;
import dev.signalindustries.signal.DevicePart;
import dev.signalindustries.signal.DeviceSettings;
import dev.signalindustries.signal.LevelSignals;
import dev.signalindustries.signal.ObservedPart;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Watches the plant of one terminal. Knows its devices, checks their alarms and records the graphs of the
 * dashboard. Devices are identified by their packed position.
 *
 * <p>Clients get nothing of this until they open the screen. See {@link TerminalMenu}.
 */
public final class TerminalBlockEntity extends BlockEntity implements MenuProvider {
    /** As often as the sensors measure. */
    public static final int SAMPLE_TICKS = SensorBlock.SAMPLE_TICKS;
    public static final int MAX_DEVICES = 1_000;
    public static final int MAX_DASHBOARD_SIZE = 6;
    /**
     * Two seconds. While players build, the plant changes all the time. After loading, the first search also
     * waits this long, because the other chunks of the plant may load later.
     */
    private static final int SAMPLES_BETWEEN_SEARCHES = 4;

    /** Of the id of a block. Far longer than those of this mod. */
    public static final int MAX_TYPE_LENGTH = 128;

    /** Saved with the data, so that a later version of the mod can convert older terminals. */
    private static final int DATA_VERSION = 1;

    /** The device and its graph, in the order in which players have added them. */
    private final Map<Long, Trend> dashboard = new LinkedHashMap<>();
    private AlarmHistory history = new AlarmHistory();
    /** The limits with which the active alarms were checked. */
    private final Map<Long, AlarmLimits> checkedLimits = new Long2ObjectOpenHashMap<>();

    /** The nearest ones come first. Null until the first search is done. */
    @Nullable
    private List<Long> devices;
    private boolean incomplete;
    /** Contains every device of the list. */
    private Long2ObjectMap<Reading> readings = new Long2ObjectOpenHashMap<>();

    @Nullable
    private PlantSearch search;
    private int samplesUntilNextSearch;
    private boolean searchedBefore;
    private int changesBeforeSearch;
    /** The devices with an active alarm that the search had to find if they are still connected. */
    private List<Long> alarmsBeforeSearch = List.of();

    private int listRevision;
    private int alarmRevision;
    private int sampleNumber;

    public TerminalBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.SCADA_TERMINAL, pos, state);
    }

    /** Runs every {@link #SAMPLE_TICKS}. */
    void sample(ServerLevel level) {
        LevelSignals signals = LevelSignals.of(level);
        updateDevices(level, signals);
        sampleNumber++;
        if (devices != null) {
            Long2ObjectMap<Reading> newReadings = new Long2ObjectOpenHashMap<>(devices.size());
            for (long device : devices) {
                newReadings.put(device, read(level, signals, device));
            }
            readings = newReadings;
        }
        dashboard.forEach((device, trend) -> trend.add(reading(device).signal()));
    }

    private void updateDevices(ServerLevel level, LevelSignals signals) {
        if (search != null && search.isDone()) {
            devices = search.devices();
            incomplete = search.isIncomplete();
            search = null;
            listRevision++;
            endAlarmsOfRemovedDevices(level);
        }
        if (samplesUntilNextSearch > 0) {
            samplesUntilNextSearch--;
        } else if (search == null && !(searchedBefore && signals.changes() == changesBeforeSearch)) {
            searchedBefore = true;
            changesBeforeSearch = signals.changes();
            alarmsBeforeSearch = history.devicesWithActiveAlarm().stream().filter(device -> isLoaded(level, device)).toList();
            search = signals.search(worldPosition, MAX_DEVICES);
            samplesUntilNextSearch = SAMPLES_BETWEEN_SEARCHES - 1;
        }
    }

    /** Also starts and ends the alarm of this device. */
    private Reading read(ServerLevel level, LevelSignals signals, long device) {
        // The part is missing if the device was removed after the last search.
        if (!(signals.part(device) instanceof ObservedPart part)) {
            return Reading.MISSING;
        }
        AnalogSignal signal = part.signal();
        Status status = part.status();
        Alarm alarm = history.active(device);
        if (part.isReady()) {
            alarm = updateAlarm(level, device, part.type(), signals.settings(device), signal, status);
        }
        return new Reading(signal == null ? Reading.NO_SIGNAL : signal.value(), status, alarm,
            part instanceof DevicePart other && other.isManual() ? other.automaticSignal().value() : Reading.NO_SIGNAL);
    }

    private Alarm updateAlarm(ServerLevel level, long device, BlockState type, DeviceSettings settings,
                              @Nullable AnalogSignal signal, Status status) {
        Alarm current = history.active(device);
        Alarm alarm = Alarm.NONE;
        if (status == Status.STOPPED) {
            alarm = Alarm.STOPPED;
        } else if (signal != null) {
            // The margin is for moving signals. New limits count immediately.
            boolean sameLimits = settings.limits().equals(checkedLimits.getOrDefault(device, settings.limits()));
            alarm = settings.limits().check(signal.value(), sameLimits ? current : Alarm.NONE);
        }
        if (alarm == Alarm.NONE) {
            checkedLimits.remove(device);
        } else {
            checkedLimits.put(device, settings.limits());
        }
        if (alarm != current) {
            if (alarm == Alarm.NONE) {
                history.end(device, level.getGameTime());
            } else {
                history.start(device, BuiltInRegistries.BLOCK.getKey(type.getBlock()).toString(), settings.name(), alarm,
                    signal == null ? Reading.NO_SIGNAL : signal.value(), level.getGameTime());
            }
            alarmsChanged();
        }
        return alarm;
    }

    /**
     * An alarm goes on while its device is not loaded, because nobody knows how it is. After loading, the
     * device is back in the list only when the next search is done.
     */
    private void endAlarmsOfRemovedDevices(ServerLevel level) {
        Set<Long> connected = new HashSet<>(devices);
        for (long device : alarmsBeforeSearch) {
            if (!connected.contains(device) && isLoaded(level, device)) {
                checkedLimits.remove(device);
                history.end(device, level.getGameTime());
                alarmsChanged();
            }
        }
    }

    private static boolean isLoaded(ServerLevel level, long device) {
        return level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(BlockPos.getX(device)),
            SectionPos.blockToSectionCoord(BlockPos.getZ(device))) != null;
    }

    private void alarmsChanged() {
        alarmRevision++;
        setChanged();
    }

    /** The nearest ones come first. Empty while the terminal searches for the first time. */
    public List<Long> devices() {
        return devices == null ? List.of() : devices;
    }

    public boolean isSearching() {
        return devices == null;
    }

    /** Whether there are more devices than a terminal can list. */
    public boolean isIncomplete() {
        return incomplete;
    }

    /** Whether the last search has found this device. */
    public boolean isConnected(long device) {
        return readings.containsKey(device);
    }

    /** {@link Reading#MISSING} if the device is not connected. */
    public Reading reading(long device) {
        return readings.getOrDefault(device, Reading.MISSING);
    }

    /** In the order of the dashboard. */
    public List<Long> dashboard() {
        return List.copyOf(dashboard.keySet());
    }

    /** One for each device on the dashboard, in the same order. */
    public List<int[]> trends() {
        return dashboard.values().stream().map(Trend::samples).toList();
    }

    /** Adds the device at the end of the dashboard or removes it. */
    public void setOnDashboard(long device, boolean onDashboard) {
        if (onDashboard == dashboard.containsKey(device)) {
            return;
        }
        if (!onDashboard) {
            dashboard.remove(device);
        } else if (dashboard.size() < MAX_DASHBOARD_SIZE) {
            dashboard.put(device, new Trend());
        } else {
            throw new IllegalStateException("The dashboard is full");
        }
        listRevision++;
        setChanged();
    }

    public List<AlarmHistory.Entry> alarms() {
        return history.entries();
    }

    public int activeAlarms() {
        return history.devicesWithActiveAlarm().size();
    }

    /** Changes with the devices and the dashboard. */
    public int listRevision() {
        return listRevision;
    }

    /** Changes with the alarms. */
    public int alarmRevision() {
        return alarmRevision;
    }

    /** Changes with each sample. */
    public int sampleNumber() {
        return sampleNumber;
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (search != null) {
            search.cancel();
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("version", DATA_VERSION);
        tag.putLongArray("dashboard", dashboard());
        ListTag alarms = new ListTag();
        for (AlarmHistory.Entry entry : history.entries()) {
            CompoundTag alarm = new CompoundTag();
            alarm.putLong("device", entry.device());
            alarm.putString("type", entry.type());
            alarm.putString("name", entry.name());
            alarm.putByte("alarm", (byte) entry.alarm().ordinal());
            alarm.putInt("signal", entry.signal());
            alarm.putLong("start", entry.start());
            alarm.putLong("end", entry.end());
            alarms.add(alarm);
        }
        tag.put("alarms", alarms);
    }

    /** Commands and damaged files can contain anything, so impossible values are ignored. */
    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        dashboard.clear();
        for (long device : tag.getLongArray("dashboard")) {
            if (dashboard.size() < MAX_DASHBOARD_SIZE) {
                dashboard.put(device, new Trend());
            }
        }
        history = new AlarmHistory();
        checkedLimits.clear();
        for (Tag element : tag.getList("alarms", Tag.TAG_COMPOUND)) {
            CompoundTag alarm = (CompoundTag) element;
            int kind = alarm.getByte("alarm");
            if (kind <= Alarm.NONE.ordinal() || kind >= Alarm.values().length) {
                continue;
            }
            int signal = alarm.getInt("signal");
            history.restore(new AlarmHistory.Entry(alarm.getLong("device"), shorten(alarm.getString("type"), MAX_TYPE_LENGTH),
                shorten(alarm.getString("name"), DeviceSettings.MAX_NAME_LENGTH), Alarm.values()[kind],
                AnalogSignal.isValid(signal) ? signal : Reading.NO_SIGNAL, alarm.getLong("start"), alarm.getLong("end")));
        }
        listRevision++;
        alarmRevision++;
        if (!searchedBefore) {
            samplesUntilNextSearch = SAMPLES_BETWEEN_SEARCHES;
        }
    }

    private static String shorten(String text, int maxLength) {
        return text.length() > maxLength ? text.substring(0, maxLength) : text;
    }

    @Override
    public Component getDisplayName() {
        return getBlockState().getBlock().getName();
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new TerminalMenu(containerId, this, (ServerPlayer) player);
    }
}
