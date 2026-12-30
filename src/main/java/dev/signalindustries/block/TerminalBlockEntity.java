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
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.Blocks;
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
    /** Every device can have a name and be replaced by another one with a name. */
    public static final int MAX_LIST_SIZE = 2 * MAX_DEVICES + MAX_DASHBOARD_SIZE;
    /**
     * Two seconds. While players build, the plant changes all the time. After loading, the first search also
     * waits this long, because the other chunks of the plant may load later.
     */
    private static final int SAMPLES_BETWEEN_SEARCHES = 4;

    /** Of the id of a block. Far longer than those of this mod. */
    public static final int MAX_TYPE_LENGTH = 128;

    /**
     * For how many samples a device has to be gone before there is an alarm. Players replace cables, and a
     * search that ran in this moment is repeated until then.
     */
    private static final int SAMPLES_UNTIL_ALARM = SAMPLES_BETWEEN_SEARCHES + 1;

    /** Saved with the data, so that a later version of the mod can convert older terminals. */
    private static final int DATA_VERSION = 2;

    /** What the terminal shows of a device that it cannot find any more. */
    private record Known(BlockState type, String name) {
        static final Known UNKNOWN = new Known(Blocks.AIR.defaultBlockState(), "");
    }

    /** The device and its graph, in the order in which players have added them. */
    private final Map<Long, Trend> dashboard = new LinkedHashMap<>();
    /** The devices that have a name or are on the dashboard. The terminal misses them when they are gone. */
    private final Map<Long, Known> known = new LinkedHashMap<>();
    /** For how many samples in a row a device has been gone. Contains only those that were gone in the last one. */
    private Map<Long, Integer> samplesGone = Map.of();
    private AlarmHistory history = new AlarmHistory();
    /** The limits with which the active alarms were checked. */
    private final Map<Long, AlarmLimits> checkedLimits = new Long2ObjectOpenHashMap<>();

    /** The nearest ones come first. Null until the first search is done. */
    @Nullable
    private List<Long> devices;
    /** The same devices. */
    private Set<Long> connected = Set.of();
    private boolean incomplete;
    private boolean reachesUnloaded;
    /** Contains every device of the list, and those that are missing. */
    private Long2ObjectMap<Reading> readings = new Long2ObjectOpenHashMap<>();

    @Nullable
    private PlantSearch search;
    private int samplesUntilNextSearch;
    private boolean searchedBefore;
    private int changesBeforeSearch;

    private int listRevision;
    private int alarmRevision;
    private int sampleNumber;

    public TerminalBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.SCADA_TERMINAL, pos, state);
    }

    /** Runs every {@link #SAMPLE_TICKS}. */
    void sample(ServerLevel level) {
        LevelSignals signals = LevelSignals.of(level);
        updateDevices(signals);
        sampleNumber++;
        if (devices != null) {
            Long2ObjectMap<Reading> newReadings = new Long2ObjectOpenHashMap<>(devices.size());
            for (long device : devices) {
                newReadings.put(device, read(level, signals, device));
            }
            checkMissingDevices(level, signals, newReadings);
            readings = newReadings;
        }
        dashboard.forEach((device, trend) -> trend.add(reading(device).signal()));
    }

    private void updateDevices(LevelSignals signals) {
        if (search != null && search.isDone()) {
            devices = search.devices();
            connected = new LongOpenHashSet(devices);
            incomplete = search.isIncomplete();
            reachesUnloaded = search.reachesUnloaded();
            search = null;
            listRevision++;
        }
        if (samplesUntilNextSearch > 0) {
            samplesUntilNextSearch--;
        } else if (search == null && !(searchedBefore && signals.changes() == changesBeforeSearch)) {
            searchedBefore = true;
            changesBeforeSearch = signals.changes();
            search = signals.search(worldPosition, MAX_DEVICES);
            samplesUntilNextSearch = SAMPLES_BETWEEN_SEARCHES - 1;
        }
    }

    /** Also starts and ends the alarm of this device. */
    private Reading read(ServerLevel level, LevelSignals signals, long device) {
        // The part is missing if the device was removed after the last search.
        if (!(signals.part(device) instanceof ObservedPart part)) {
            return Reading.automatic(Reading.NO_SIGNAL, Status.MISSING, history.active(device));
        }
        DeviceSettings settings = signals.settings(device);
        remember(device, new Known(part.type(), settings.name()));
        Status status = part.status();
        // A failed device does not send or use its signal.
        int signal = status == Status.FAILED ? Reading.NO_SIGNAL : valueOf(part.signal());
        if (part.isReady()) {
            updateAlarm(level, device, settings.limits(), signal, status);
        }
        return part instanceof DevicePart other && other.isManual()
            ? new Reading(signal, status, history.active(device), true, valueOf(other.automaticSignal()))
            : Reading.automatic(signal, status, history.active(device));
    }

    private static int valueOf(@Nullable AnalogSignal signal) {
        return signal == null ? Reading.NO_SIGNAL : signal.value();
    }

    /** Only if the terminal has a reason to miss this device later. */
    private void remember(long device, Known now) {
        Known before = known.get(device);
        if (now.name.isEmpty() && !dashboard.containsKey(device)) {
            if (before != null) {
                known.remove(device);
                setChanged();
            }
        } else if (!now.equals(before) && (before != null || known.size() < MAX_DEVICES)) {
            known.put(device, now);
            setChanged();
        }
    }

    private void updateAlarm(ServerLevel level, long device, AlarmLimits limits, int signal, Status status) {
        Alarm current = history.active(device);
        Alarm alarm = switch (status) {
            // Nobody knows how it is.
            case NOT_LOADED -> current;
            case FAILED -> Alarm.FAILED;
            case STOPPED -> Alarm.STOPPED;
            case NO_SIGNAL, WAITING -> Alarm.NO_SIGNAL;
            // The margin is for moving signals. New limits count immediately.
            default -> signal == Reading.NO_SIGNAL ? Alarm.NONE
                : limits.check(signal, limits.equals(checkedLimits.getOrDefault(device, limits)) ? current : Alarm.NONE);
        };
        if (alarm == Alarm.NONE) {
            checkedLimits.remove(device);
        } else {
            checkedLimits.put(device, limits);
        }
        setAlarm(level, device, alarm, signal);
    }

    private void setAlarm(ServerLevel level, long device, Alarm alarm, int signal) {
        if (alarm == history.active(device)) {
            return;
        }
        if (alarm == Alarm.NONE) {
            history.end(device, level.getGameTime());
        } else {
            Known now = LevelSignals.of(level).part(device) instanceof ObservedPart part
                ? new Known(part.type(), LevelSignals.of(level).settings(device).name()) : describe(device);
            history.start(device, BuiltInRegistries.BLOCK.getKey(now.type.getBlock()).toString(), now.name, alarm, signal,
                level.getGameTime());
        }
        alarmRevision++;
        setChanged();
    }

    /**
     * Looks after the devices that the last search has not found. An alarm goes on while nobody knows how the
     * device is, because it or the way to it is not loaded.
     */
    private void checkMissingDevices(ServerLevel level, LevelSignals signals, Map<Long, Reading> newReadings) {
        Set<Long> missing = new LinkedHashSet<>(missingDevices());
        history.devicesWithActiveAlarm().stream().filter(device -> !connected.contains(device)).forEach(missing::add);
        // A new map, so that the time starts again for a device that returns or is not loaded for a while.
        Map<Long, Integer> stillGone = new Long2ObjectOpenHashMap<>();
        for (long device : missing) {
            boolean loaded = signals.isLoaded(device);
            boolean gone = loaded && !(signals.part(device) instanceof ObservedPart);
            // With an incomplete list, it may only be too far away.
            boolean cutOff = loaded && !reachesUnloaded && !incomplete;
            if (gone || cutOff) {
                int samples = samplesGone.getOrDefault(device, 0) + 1;
                stillGone.put(device, samples);
                if (!isExpected(device)) {
                    checkedLimits.remove(device);
                    setAlarm(level, device, Alarm.NONE, Reading.NO_SIGNAL);
                } else if (samples >= SAMPLES_UNTIL_ALARM) {
                    checkedLimits.remove(device);
                    setAlarm(level, device, Alarm.NOT_CONNECTED, Reading.NO_SIGNAL);
                }
            }
            newReadings.put(device, Reading.automatic(Reading.NO_SIGNAL,
                gone || loaded && !reachesUnloaded ? Status.MISSING : Status.NOT_LOADED, history.active(device)));
        }
        samplesGone = stillGone;
    }

    private boolean isExpected(long device) {
        return known.containsKey(device) || dashboard.containsKey(device);
    }

    /** The devices that have a name or are on the dashboard, but are not connected or not loaded. */
    public List<Long> missingDevices() {
        return Stream.concat(dashboard.keySet().stream(), known.keySet().stream())
            .distinct().filter(device -> !connected.contains(device)).toList();
    }

    private Known describe(long device) {
        return known.getOrDefault(device, Known.UNKNOWN);
    }

    /** The block of a missing device and its channel, or air if it is not known. */
    public BlockState lastType(long device) {
        return describe(device).type;
    }

    /** The name of a missing device. The settings of a removed block are gone. */
    public String lastName(long device) {
        return describe(device).name;
    }

    /** The players do not miss this device any more. */
    public void forget(long device) {
        if (connected.contains(device)) {
            throw new IllegalArgumentException("The terminal would find this device again");
        }
        dashboard.remove(device);
        known.remove(device);
        checkedLimits.remove(device);
        setAlarm((ServerLevel) level, device, Alarm.NONE, Reading.NO_SIGNAL);
        listRevision++;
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
        return connected.contains(device);
    }

    /** {@link Reading#MISSING} if the terminal does not know the device. */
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
            // Otherwise the terminal would miss a device that is removed before the next sample.
            if (lastName(device).isEmpty()) {
                known.remove(device);
            }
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
        ListTag devices = new ListTag();
        known.forEach((pos, device) -> {
            CompoundTag saved = new CompoundTag();
            saved.putLong("pos", pos);
            saved.put("type", NbtUtils.writeBlockState(device.type));
            saved.putString("name", device.name);
            devices.add(saved);
        });
        tag.put("devices", devices);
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
        known.clear();
        samplesGone = Map.of();
        // Version 1 did not have them. The terminal then learns them when it finds them.
        for (Tag element : tag.getList("devices", Tag.TAG_COMPOUND)) {
            CompoundTag device = (CompoundTag) element;
            if (known.size() < MAX_DEVICES) {
                known.put(device.getLong("pos"), new Known(
                    NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), device.getCompound("type")),
                    shorten(device.getString("name"), DeviceSettings.MAX_NAME_LENGTH)));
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
