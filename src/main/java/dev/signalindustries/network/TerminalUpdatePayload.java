package dev.signalindustries.network;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.block.TerminalBlockEntity;
import dev.signalindustries.core.scada.Alarm;
import dev.signalindustries.core.scada.AlarmHistory;
import dev.signalindustries.core.scada.Reading;
import dev.signalindustries.core.scada.Status;
import dev.signalindustries.core.scada.Trend;
import dev.signalindustries.core.signal.LossReaction;
import dev.signalindustries.signal.DeviceSettings;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.util.ByIdMap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What has changed since the last update of an open terminal screen. The server sends it to the player who
 * has this screen open.
 *
 * @param plant if other devices are in the list than before, or in another order, or if the dashboard has changed
 * @param changedDevices the devices with new settings, if the list is still the same
 * @param trends the complete graphs of the dashboard, in its order, if the dashboard has changed
 * @param alarms if one has started or ended
 * @param samples if the terminal has measured
 */
public record TerminalUpdatePayload(int containerId, Optional<Plant> plant, List<ChangedDevice> changedDevices,
                                    Optional<List<List<Integer>>> trends, Optional<Alarms> alarms,
                                    Optional<Samples> samples) implements CustomPacketPayload {
    /**
     * A device in the list.
     *
     * @param type its block and channel, or air if they are not known
     * @param low its lower alarm limit
     * @param high its upper alarm limit
     * @param lossReaction what it does without a signal, if it is a machine
     */
    public record Device(long pos, BlockState type, String name, int low, int high, LossReaction lossReaction) {
        static final StreamCodec<ByteBuf, Device> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, Device::pos,
            ByteBufCodecs.idMapper(Block.BLOCK_STATE_REGISTRY), Device::type,
            ByteBufCodecs.stringUtf8(DeviceSettings.MAX_NAME_LENGTH), Device::name,
            ByteBufCodecs.VAR_INT, Device::low,
            ByteBufCodecs.VAR_INT, Device::high,
            LOSS_REACTION, Device::lossReaction,
            Device::new);

        public boolean has(DeviceSettings settings) {
            return name.equals(settings.name()) && low == settings.limits().low() && high == settings.limits().high()
                && lossReaction == settings.lossReaction();
        }
    }

    /**
     * @param devices the connected ones, and after them the {@linkplain TerminalBlockEntity#missingDevices missing} ones
     * @param connected how many of them are connected
     * @param dashboard positions
     */
    public record Plant(boolean searching, boolean incomplete, List<Device> devices, int connected, List<Long> dashboard) {
        public static final Plant UNKNOWN = new Plant(true, false, List.of(), 0, List.of());

        static final StreamCodec<ByteBuf, Plant> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, Plant::searching,
            ByteBufCodecs.BOOL, Plant::incomplete,
            Device.CODEC.apply(ByteBufCodecs.list(TerminalBlockEntity.MAX_LIST_SIZE)), Plant::devices,
            ByteBufCodecs.VAR_INT, Plant::connected,
            ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list(TerminalBlockEntity.MAX_DASHBOARD_SIZE)), Plant::dashboard,
            Plant::new);

        /** Whether only the settings of devices can be different. */
        public boolean hasSameList(Plant other) {
            if (searching != other.searching || incomplete != other.incomplete || connected != other.connected
                || devices.size() != other.devices.size() || !dashboard.equals(other.dashboard)) {
                return false;
            }
            for (int i = 0; i < devices.size(); i++) {
                if (devices.get(i).pos != other.devices.get(i).pos) {
                    return false;
                }
            }
            return true;
        }

        /** @param before has the {@linkplain #hasSameList same list} */
        public List<ChangedDevice> changesSince(Plant before) {
            List<ChangedDevice> changes = new ArrayList<>();
            for (int i = 0; i < devices.size(); i++) {
                if (!devices.get(i).equals(before.devices.get(i))) {
                    changes.add(new ChangedDevice(i, devices.get(i)));
                }
            }
            return changes;
        }

        public Plant with(List<ChangedDevice> changes) {
            List<Device> newDevices = new ArrayList<>(devices);
            changes.forEach(change -> newDevices.set(change.index, change.device));
            return new Plant(searching, incomplete, newDevices, connected, dashboard);
        }
    }

    /** @param index in the list of devices */
    public record ChangedDevice(int index, Device device) {
        static final StreamCodec<ByteBuf, ChangedDevice> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ChangedDevice::index,
            Device.CODEC, ChangedDevice::device,
            ChangedDevice::new);
    }

    /** @param active can be more than the entries show */
    public record Alarms(int active, List<AlarmHistory.Entry> entries) {
        public static final Alarms NONE = new Alarms(0, List.of());

        static final StreamCodec<ByteBuf, Alarms> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Alarms::active,
            StreamCodec.of(Alarms::write, Alarms::read).apply(ByteBufCodecs.list(AlarmHistory.MAX_ENTRIES)), Alarms::entries,
            Alarms::new);

        private static void write(ByteBuf buffer, AlarmHistory.Entry entry) {
            ByteBufCodecs.VAR_LONG.encode(buffer, entry.device());
            TYPE_NAME.encode(buffer, entry.type());
            ByteBufCodecs.stringUtf8(DeviceSettings.MAX_NAME_LENGTH).encode(buffer, entry.name());
            ALARM.encode(buffer, entry.alarm());
            SIGNAL.encode(buffer, entry.signal());
            ByteBufCodecs.VAR_LONG.encode(buffer, entry.start());
            ByteBufCodecs.VAR_LONG.encode(buffer, entry.end());
        }

        private static AlarmHistory.Entry read(ByteBuf buffer) {
            return new AlarmHistory.Entry(ByteBufCodecs.VAR_LONG.decode(buffer), TYPE_NAME.decode(buffer),
                ByteBufCodecs.stringUtf8(DeviceSettings.MAX_NAME_LENGTH).decode(buffer), ALARM.decode(buffer),
                SIGNAL.decode(buffer), ByteBufCodecs.VAR_LONG.decode(buffer), ByteBufCodecs.VAR_LONG.decode(buffer));
        }
    }

    /** @param index in the list of devices */
    public record Change(int index, Reading reading) {
        static final StreamCodec<ByteBuf, Change> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Change::index,
            READING, Change::reading,
            Change::new);
    }

    /**
     * @param extendsTrends whether every graph gets the current signal of its device as its next sample.
     *     False if {@link TerminalUpdatePayload#trends} already contains it.
     * @param changes only devices whose reading is not the same as before
     */
    public record Samples(boolean extendsTrends, List<Change> changes) {
        static final StreamCodec<ByteBuf, Samples> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, Samples::extendsTrends,
            Change.CODEC.apply(ByteBufCodecs.list(TerminalBlockEntity.MAX_LIST_SIZE)), Samples::changes,
            Samples::new);
    }

    private static final StreamCodec<ByteBuf, String> TYPE_NAME = ByteBufCodecs.stringUtf8(TerminalBlockEntity.MAX_TYPE_LENGTH);
    private static final StreamCodec<ByteBuf, Alarm> ALARM = enumCodec(Alarm.values());
    private static final StreamCodec<ByteBuf, Status> STATUS = enumCodec(Status.values());
    static final StreamCodec<ByteBuf, LossReaction> LOSS_REACTION = enumCodec(LossReaction.values());
    /** Moves "no signal", which is -1, to 0. Negative numbers would need five bytes. */
    private static final StreamCodec<ByteBuf, Integer> SIGNAL = ByteBufCodecs.VAR_INT.map(value -> value - 1, value -> value + 1);
    private static final StreamCodec<ByteBuf, Reading> READING = StreamCodec.composite(
        SIGNAL, Reading::signal,
        STATUS, Reading::status,
        ALARM, Reading::alarm,
        ByteBufCodecs.BOOL, Reading::isManual,
        SIGNAL, Reading::automaticSignal,
        Reading::new);

    public static final Type<TerminalUpdatePayload> TYPE = new Type<>(SignalIndustries.id("terminal_update"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TerminalUpdatePayload> CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, TerminalUpdatePayload::containerId,
        ByteBufCodecs.optional(Plant.CODEC), TerminalUpdatePayload::plant,
        ChangedDevice.CODEC.apply(ByteBufCodecs.list(TerminalBlockEntity.MAX_LIST_SIZE)), TerminalUpdatePayload::changedDevices,
        ByteBufCodecs.optional(SIGNAL.apply(ByteBufCodecs.<ByteBuf, Integer>list(Trend.LENGTH))
            .apply(ByteBufCodecs.list(TerminalBlockEntity.MAX_DASHBOARD_SIZE))), TerminalUpdatePayload::trends,
        ByteBufCodecs.optional(Alarms.CODEC), TerminalUpdatePayload::alarms,
        ByteBufCodecs.optional(Samples.CODEC), TerminalUpdatePayload::samples,
        TerminalUpdatePayload::new);

    private static <E extends Enum<E>> StreamCodec<ByteBuf, E> enumCodec(E[] values) {
        return ByteBufCodecs.idMapper(ByIdMap.continuous(Enum::ordinal, values, ByIdMap.OutOfBoundsStrategy.ZERO), Enum::ordinal);
    }

    @Override
    public Type<TerminalUpdatePayload> type() {
        return TYPE;
    }
}
