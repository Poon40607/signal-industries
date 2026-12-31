package dev.signalindustries.menu;

import dev.signalindustries.block.TerminalBlockEntity;
import dev.signalindustries.core.scada.AlarmLimits;
import dev.signalindustries.core.scada.Reading;
import dev.signalindustries.core.scada.Trend;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.network.ManualSignalPayload;
import dev.signalindustries.network.TerminalUpdatePayload;
import dev.signalindustries.network.TerminalUpdatePayload.Alarms;
import dev.signalindustries.network.TerminalUpdatePayload.Change;
import dev.signalindustries.network.TerminalUpdatePayload.ChangedDevice;
import dev.signalindustries.network.TerminalUpdatePayload.Device;
import dev.signalindustries.network.TerminalUpdatePayload.Plant;
import dev.signalindustries.network.TerminalUpdatePayload.Samples;
import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.registry.ModMenus;
import dev.signalindustries.signal.DeviceChange;
import dev.signalindustries.signal.DevicePart;
import dev.signalindustries.signal.DeviceSettings;
import dev.signalindustries.signal.LevelSignals;
import dev.signalindustries.signal.ObservedPart;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Connects the screen of a terminal with the block on the server.
 *
 * <p>Vanilla's menu data has a fixed size, but a plant has not. So the server sends
 * {@link TerminalUpdatePayload}, first with everything and then with what has changed.
 */
public final class TerminalMenu extends AbstractContainerMenu {
    /** The server's answer to a request. */
    public enum Reply {
        NONE,
        ACCEPTED,
        /** A number is not possible. This mod's screen does not send such a request. */
        INVALID,
        /** The device is not connected with this terminal, at least not any more. */
        NOT_CONNECTED,
        /** The terminal cannot forget a device that is connected. */
        CONNECTED,
        DASHBOARD_FULL,
        TOO_FAST,
        /** Minecraft does not let this player change anything at the place of the device. */
        PROTECTED
    }

    private final ContainerLevelAccess access;
    /** Also counts the replies, so that the client notices the same reply twice. */
    private final DataSlot reply = addDataSlot(DataSlot.standalone());

    /** Null on the client. */
    @Nullable
    private final TerminalBlockEntity terminal;
    @Nullable
    private final ServerPlayer player;

    /** On the client, what the server has sent. On the server, what the client knows. */
    private Plant plant = Plant.UNKNOWN;
    private Alarms alarms = Alarms.NONE;
    /** One for each device of the plant. */
    private List<Reading> readings = new ArrayList<>();
    /** One for each device on the dashboard. Only on the client. */
    private List<Trend> trends = List.of();

    private boolean sentAnything;
    private int sentListRevision;
    private int sentSettingsChanges;
    private int sentAlarmRevision;
    private int sentSampleNumber;

    /** On the server. */
    public TerminalMenu(int containerId, TerminalBlockEntity terminal, ServerPlayer player) {
        super(ModMenus.TERMINAL, containerId);
        this.terminal = terminal;
        this.player = player;
        this.access = ContainerLevelAccess.create(terminal.getLevel(), terminal.getBlockPos());
    }

    /** On the client. */
    public TerminalMenu(int containerId, Inventory inventory) {
        super(ModMenus.TERMINAL, containerId);
        this.terminal = null;
        this.player = null;
        this.access = ContainerLevelAccess.NULL;
    }

    public Plant plant() {
        return plant;
    }

    public Alarms alarms() {
        return alarms;
    }

    /** One for each device of {@link #plant}, in the same order. */
    public List<Reading> readings() {
        return readings;
    }

    /** One for each device on the dashboard, in the same order. */
    public List<Trend> trends() {
        return trends;
    }

    public Reply reply() {
        return Reply.values()[reply.get() % Reply.values().length];
    }

    /** Changes with every reply. */
    public int replyNumber() {
        return reply.get();
    }

    public void reply(Reply newReply) {
        int replies = reply.get() / Reply.values().length;
        reply.set((replies + 1) % 1000 * Reply.values().length + newReply.ordinal());
    }

    /** On the client. */
    public void receive(TerminalUpdatePayload update) {
        update.plant().ifPresent(newPlant -> {
            plant = newPlant;
            readings = new ArrayList<>(plant.devices().stream().map(device -> Reading.MISSING).toList());
        });
        // A new object, because the screen compares it with the one that it has drawn.
        if (!update.changedDevices().isEmpty()) {
            plant = plant.with(update.changedDevices());
        }
        update.trends().ifPresent(samples -> trends = samples.stream().map(list -> {
            Trend trend = new Trend();
            list.forEach(trend::add);
            return trend;
        }).toList());
        update.alarms().ifPresent(newAlarms -> alarms = newAlarms);
        update.samples().ifPresent(samples -> {
            samples.changes().forEach(change -> readings.set(change.index(), change.reading()));
            if (samples.extendsTrends()) {
                for (int i = 0; i < trends.size(); i++) {
                    trends.get(i).add(reading(plant.dashboard().get(i)).signal());
                }
            }
        });
    }

    /** The index in the lists of devices and readings, or -1. */
    public int indexOf(long device) {
        return IntStream.range(0, plant.devices().size())
            .filter(i -> plant.devices().get(i).pos() == device).findFirst().orElse(-1);
    }

    /** Whether the terminal can find this device. The others in the list are missing. On the client. */
    public boolean isConnected(long device) {
        int index = indexOf(device);
        return index >= 0 && index < plant.connected();
    }

    public Reading reading(long device) {
        int index = indexOf(device);
        return index < 0 ? Reading.MISSING : readings.get(index);
    }

    /** Runs every tick on the server. */
    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (player != null) {
            nextUpdate().ifPresent(update -> ServerPlayNetworking.send(player, update));
        }
    }

    /** What the client does not know yet. Assumes that the client receives it. */
    public Optional<TerminalUpdatePayload> nextUpdate() {
        LevelSignals signals = LevelSignals.of((ServerLevel) terminal.getLevel());
        Optional<Plant> newPlant = Optional.empty();
        List<ChangedDevice> changedDevices = List.of();
        Optional<List<List<Integer>>> newTrends = Optional.empty();
        if (sentAnything && sentListRevision == terminal.listRevision()) {
            if (sentSettingsChanges != signals.settingsChanges()) {
                changedDevices = changedSettings(signals);
                plant = plant.with(changedDevices);
            }
        } else {
            sentListRevision = terminal.listRevision();
            Plant current = currentPlant(signals);
            if (!sentAnything || !current.dashboard().equals(plant.dashboard())) {
                newTrends = Optional.of(terminal.trends().stream()
                    .map(samples -> IntStream.of(samples).boxed().toList()).toList());
            }
            // Any building in the dimension starts a search, which usually finds the same devices as before.
            if (sentAnything && current.hasSameList(plant)) {
                changedDevices = current.changesSince(plant);
            } else {
                newPlant = Optional.of(current);
                readings = null;
            }
            plant = current;
        }
        sentSettingsChanges = signals.settingsChanges();

        Optional<Alarms> newAlarms = Optional.empty();
        if (!sentAnything || sentAlarmRevision != terminal.alarmRevision()) {
            sentAlarmRevision = terminal.alarmRevision();
            alarms = new Alarms(terminal.activeAlarms(), List.copyOf(terminal.alarms()));
            newAlarms = Optional.of(alarms);
        }

        Optional<Samples> samples = Optional.empty();
        if (readings == null || sentSampleNumber != terminal.sampleNumber()) {
            boolean extendsTrends = newTrends.isEmpty() && sentSampleNumber != terminal.sampleNumber();
            samples = Optional.of(new Samples(extendsTrends, updateReadings()));
            sentSampleNumber = terminal.sampleNumber();
        }

        sentAnything = true;
        return newPlant.isEmpty() && changedDevices.isEmpty() && newTrends.isEmpty() && newAlarms.isEmpty() && samples.isEmpty()
            ? Optional.empty()
            : Optional.of(new TerminalUpdatePayload(containerId, newPlant, changedDevices, newTrends, newAlarms, samples));
    }

    private Plant currentPlant(LevelSignals signals) {
        List<Long> dashboard = terminal.dashboard();
        List<Device> devices = new ArrayList<>();
        terminal.devices().forEach(device -> devices.add(describe(signals, device)));
        terminal.missingDevices().forEach(device -> devices.add(describe(signals, device)));
        return new Plant(terminal.isSearching(), terminal.isIncomplete(), devices, terminal.devices().size(), dashboard);
    }

    /** Every change in the dimension counts, but it rarely concerns more than one device. So this does not describe them all. */
    private List<ChangedDevice> changedSettings(LevelSignals signals) {
        List<ChangedDevice> changes = new ArrayList<>();
        for (int i = 0; i < plant.devices().size(); i++) {
            Device before = plant.devices().get(i);
            if (!before.has(signals.settings(before.pos()))) {
                Device now = describe(signals, before.pos());
                // The settings of a missing device are gone, but not what the terminal shows of it.
                if (!now.equals(before)) {
                    changes.add(new ChangedDevice(i, now));
                }
            }
        }
        return changes;
    }

    private Device describe(LevelSignals signals, long device) {
        DeviceSettings settings = signals.settings(device);
        boolean exists = signals.part(device) instanceof ObservedPart;
        BlockState type = signals.part(device) instanceof ObservedPart part ? part.type() : terminal.lastType(device);
        return new Device(device, type, exists ? settings.name() : terminal.lastName(device),
            settings.limits().low(), settings.limits().high(), settings.lossReaction());
    }

    private List<Change> updateReadings() {
        List<Change> changes = new ArrayList<>();
        List<Reading> current = new ArrayList<>(plant.devices().size());
        for (Device device : plant.devices()) {
            Reading reading = terminal.reading(device.pos());
            // The client expects missing devices after it has received a new list.
            if (!reading.equals(readings == null ? Reading.MISSING : readings.get(current.size()))) {
                changes.add(new Change(current.size(), reading));
            }
            current.add(reading);
        }
        readings = current;
        return changes;
    }

    /** Handles a request from the player who has this menu open. The caller has checked the player. */
    public void configure(long device, DeviceChange change) {
        LevelSignals signals = LevelSignals.of((ServerLevel) terminal.getLevel());
        DeviceSettings before = signals.settings(device);
        int low = change.low().orElse(before.limits().low());
        int high = change.high().orElse(before.limits().high());
        // Each player may have changed one of them, and only together they are impossible.
        if (!AlarmLimits.areValid(low, high)) {
            reply(Reply.INVALID);
            return;
        }
        boolean wasOnDashboard = terminal.dashboard().contains(device);
        boolean onDashboard = change.onDashboard().orElse(wasOnDashboard);
        if (!terminal.isConnected(device) || !(signals.part(device) instanceof ObservedPart)) {
            reply(Reply.NOT_CONNECTED);
            return;
        }
        // The dashboard belongs to the terminal and not to the device.
        if (change.changesDevice() && isProtected(device)) {
            reply(Reply.PROTECTED);
            return;
        }
        if (onDashboard && !wasOnDashboard && terminal.dashboard().size() == TerminalBlockEntity.MAX_DASHBOARD_SIZE) {
            reply(Reply.DASHBOARD_FULL);
            return;
        }
        terminal.setOnDashboard(device, onDashboard);
        signals.configure(device, new DeviceSettings(change.name().orElse(before.name()), new AlarmLimits(low, high),
            change.lossReaction().orElse(before.lossReaction()), before.manualSignal()));
        reply(Reply.ACCEPTED);
    }

    /** Handles a request from the player who has this menu open. The caller has checked the player. */
    public void forget(long device) {
        if (terminal.isConnected(device)) {
            reply(Reply.CONNECTED);
        } else if (!terminal.missingDevices().contains(device)) {
            // Someone else was faster.
            reply(Reply.NOT_CONNECTED);
        } else {
            terminal.forget(device);
            reply(Reply.ACCEPTED);
        }
    }

    /**
     * Handles a request from the player who has this menu open. The caller has checked the player.
     *
     * @param signal can be {@link ManualSignalPayload#AUTOMATIC}
     */
    public void setManualSignal(long device, int signal) {
        LevelSignals signals = LevelSignals.of((ServerLevel) terminal.getLevel());
        if (signal != ManualSignalPayload.AUTOMATIC && !AnalogSignal.isValid(signal)) {
            reply(Reply.INVALID);
        } else if (!terminal.isConnected(device) || !(signals.part(device) instanceof DevicePart)) {
            reply(Reply.NOT_CONNECTED);
        } else if (isProtected(device)) {
            reply(Reply.PROTECTED);
        } else {
            signals.configure(device, signals.settings(device).withManualSignal(
                signal == ManualSignalPayload.AUTOMATIC ? null : new AnalogSignal(signal)));
            reply(Reply.ACCEPTED);
        }
    }

    /** Whether the player could not change this block by hand either, for example in the spawn protection. */
    private boolean isProtected(long device) {
        return player != null && !terminal.getLevel().mayInteract(player, BlockPos.of(device));
    }

    /** Minecraft closes the screen when this is false, for example because the player walked away. */
    @Override
    public boolean stillValid(Player player) {
        if (terminal == null) {
            return true;
        }
        // The block may have been replaced by another terminal.
        return !terminal.isRemoved() && player.getAbilities().mayBuild
            && stillValid(access, player, ModBlocks.SCADA_TERMINAL);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }
}
