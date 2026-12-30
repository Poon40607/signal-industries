package dev.signalindustries.core.network;

import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * Simulates signals on a graph of cables and devices.
 *
 * <p>Connected nodes form a network. On each of its {@value #CHANNELS} channels, a network carries
 * the strongest value that any output drives. Without such an output it has no signal, which is not the
 * same as the value 0. Inside this package, null stands for no signal.
 *
 * <p>The simulation advances in steps: devices read the values of the current step, and what they
 * write takes effect in the next one. Every pass through a device therefore takes exactly one step.
 * That defines feedback loops, and it makes the result independent of the order in which devices run.
 *
 * <p>{@link #tick} limits the work done per call. A step that exceeds the limit continues in the
 * next call, so overload slows the simulation down without changing its results. Edits made during
 * an unfinished step take effect in the next step. See docs/adr/0004-signal-engine.md.
 *
 * <p>Not thread-safe. Use it from the server thread only.
 */
public final class SignalEngine {
    public static final int CHANNELS = 16;

    /** The parts of a step, in order. */
    private enum Phase { TOPOLOGY, REBUILD, OUTPUTS, COMBINE, RESOLVE, EVALUATE, DONE }

    private final NetworkGraph graph = new NetworkGraph(this::combineAllGroups, this::resolveAllChannels);
    private Phase phase = Phase.DONE;
    private boolean ticking;

    private final Deque<Runnable> edits = new ArrayDeque<>();
    /** Edits that belong to the current step. Later ones wait for the next step. */
    private int editsInStep;

    private final Deque<Port> writtenOutputs = new ArrayDeque<>();
    /** Groups whose outputs have changed. */
    private final Deque<PortGroup> uncombined = new ArrayDeque<>();
    /** Channels in which a group has changed. */
    private final Deque<SignalNetwork.Channel> unresolved = new ArrayDeque<>();
    /** Progress in the first unresolved channel, which is visited twice, and the strongest value so far. */
    private int groupCursor;
    private AnalogSignal strongest;

    /** Devices to evaluate in the current step. */
    private LinkedHashSet<SignalDevice> ready = new LinkedHashSet<>();
    /** Devices to evaluate in the next step. */
    private LinkedHashSet<SignalDevice> woken = new LinkedHashSet<>();

    /** Adds a cable to region 0. */
    public SignalNode addCable() {
        return addCable(0);
    }

    /**
     * Regions make changes to large networks fast and have no other effect. Give nodes that are
     * close together the same number, so that most connections stay inside a region. A change costs
     * about the size of its region plus the number of regions that the network touches.
     */
    public SignalNode addCable(long region) {
        SignalNode cable = new SignalNode(this, region);
        edits.add(() -> graph.add(cable));
        return cable;
    }

    /** Adds a device to region 0. */
    public SignalDevice addDevice(DeviceLogic logic, PortSpec... ports) {
        return addDevice(0, logic, ports);
    }

    /** @param region see {@link #addCable(long)} */
    public SignalDevice addDevice(long region, DeviceLogic logic, PortSpec... ports) {
        SignalDevice device = new SignalDevice(this, region, logic, List.of(ports));
        device.ports.forEach(port -> edits.add(() -> graph.add(port)));
        woken.add(device);
        return device;
    }

    /** Does nothing if the nodes are already connected. */
    public void connect(SignalNode a, SignalNode b) {
        requirePresent(a);
        requirePresent(b);
        if (a == b) {
            throw new IllegalArgumentException("Cannot connect a node to itself");
        }
        edits.add(() -> graph.connect(a, b));
    }

    /** Does nothing if the nodes are not connected. */
    public void disconnect(SignalNode a, SignalNode b) {
        requirePresent(a);
        requirePresent(b);
        edits.add(() -> graph.disconnect(a, b));
    }

    public void removeCable(SignalNode cable) {
        if (cable instanceof Port) {
            throw new IllegalArgumentException("Ports are removed together with their device");
        }
        requirePresent(cable);
        cable.removed = true;
        edits.add(() -> graph.remove(cable));
    }

    /** The device is not evaluated again, even if a step is in progress. */
    public void removeDevice(SignalDevice device) {
        requirePresent(device);
        device.removed = true;
        for (Port port : device.ports) {
            port.removed = true;
            edits.add(() -> graph.remove(port));
        }
    }

    /** Evaluates the device in the next step even if its inputs have not changed. */
    public void wake(SignalDevice device) {
        requirePresent(device);
        woken.add(device);
    }

    /**
     * Starts a step, or continues the one in progress.
     *
     * @param maxWork limit in units of roughly one node, connection or port visited. It can be
     *     exceeded by the size of the last item: one node's connections, one device's ports and
     *     {@link DeviceLogic#work}, or what a network has in one region, such as its inputs on one channel.
     * @return true if the step was completed
     */
    public boolean tick(int maxWork) {
        if (maxWork <= 0) {
            throw new IllegalArgumentException("maxWork must be positive, got " + maxWork);
        }
        if (ticking) {
            throw new IllegalStateException("A device may not tick its own engine");
        }
        ticking = true;
        try {
            if (phase == Phase.DONE) {
                beginStep();
            }
            int remaining = maxWork;
            while (phase != Phase.DONE) {
                if (!hasWork()) {
                    phase = Phase.values()[phase.ordinal() + 1];
                } else if (remaining > 0) {
                    remaining -= doNextItem(remaining);
                } else {
                    return false;
                }
            }
            return true;
        } finally {
            ticking = false;
        }
    }

    private void beginStep() {
        phase = Phase.TOPOLOGY;
        editsInStep = edits.size();
        // The previous step emptied "ready".
        LinkedHashSet<SignalDevice> empty = ready;
        ready = woken;
        woken = empty;
    }

    private boolean hasWork() {
        return switch (phase) {
            case TOPOLOGY -> editsInStep > 0;
            case REBUILD -> graph.needsRebuild();
            case OUTPUTS -> !writtenOutputs.isEmpty();
            case COMBINE -> !uncombined.isEmpty();
            case RESOLVE -> !unresolved.isEmpty();
            case EVALUATE -> !ready.isEmpty();
            case DONE -> false;
        };
    }

    /** Returns the work done. */
    private int doNextItem(int maxWork) {
        return switch (phase) {
            case TOPOLOGY -> applyNextEdit();
            case REBUILD -> graph.rebuildNext();
            case OUTPUTS -> applyNextOutput();
            case COMBINE -> combineNextGroup();
            case RESOLVE -> resolveNextChannel(maxWork);
            case EVALUATE -> evaluateNextDevice();
            case DONE -> throw new IllegalStateException();
        };
    }

    private int applyNextEdit() {
        editsInStep--;
        edits.remove().run();
        return 1;
    }

    private void combineAllGroups(Fragment fragment) {
        fragment.groups.forEach(this::combineLater);
    }

    private void combineLater(PortGroup group) {
        if (!group.queued) {
            group.queued = true;
            uncombined.add(group);
        }
    }

    private void resolveAllChannels(SignalNetwork network) {
        for (SignalNetwork.Channel channel : network.channels) {
            if (channel != null) {
                resolveLater(channel);
            }
        }
    }

    private void resolveLater(SignalNetwork.Channel channel) {
        if (!channel.queued) {
            channel.queued = true;
            unresolved.add(channel);
        }
    }

    private int applyNextOutput() {
        Port port = writtenOutputs.remove();
        port.value = port.staged;
        port.dropWritten();
        if (port.fragment != null) {
            if (port.group.outputs.size() == 1) {
                setStrongest(port.group, port.value);
            } else {
                combineLater(port.group);
            }
        }
        return 1;
    }

    private void setStrongest(PortGroup group, AnalogSignal value) {
        if (!Objects.equals(group.strongest, value)) {
            group.strongest = value;
            resolveLater(group.networkChannel);
        }
    }

    /** Finds the strongest output of a group. */
    private int combineNextGroup() {
        PortGroup group = uncombined.remove();
        group.queued = false;
        AnalogSignal value = null;
        for (Port output : group.outputs) {
            value = stronger(value, output.value);
        }
        setStrongest(group, value);
        return 1 + group.outputs.size();
    }

    /** Finds the strongest group of a channel, then goes through all groups again to deliver the result. */
    private int resolveNextChannel(int maxWork) {
        SignalNetwork.Channel channel = unresolved.peek();
        int groups = channel.groups.size();
        int work = 0;
        for (; groupCursor < groups && work < maxWork; groupCursor++, work++) {
            strongest = stronger(strongest, channel.groups.get(groupCursor).strongest);
        }
        for (; groupCursor >= groups && groupCursor < 2 * groups && work < maxWork; groupCursor++) {
            work += 1 + deliver(channel.groups.get(groupCursor - groups), strongest);
        }
        if (groupCursor == 2 * groups) {
            channel.value = strongest;
            channel.queued = false;
            unresolved.remove();
            groupCursor = 0;
            strongest = null;
        }
        return work;
    }

    /** No signal is weaker than the value 0. */
    private static AnalogSignal stronger(AnalogSignal a, AnalogSignal b) {
        return a == null ? b : b == null ? a : a.max(b);
    }

    /** Returns the number of ports visited. */
    private int deliver(PortGroup group, AnalogSignal value) {
        if (group.hasDelivered && Objects.equals(group.delivered, value)) {
            return 0;
        }
        group.hasDelivered = true;
        group.delivered = value;
        for (Port input : group.inputs) {
            if (!Objects.equals(input.value, value)) {
                input.value = value;
                ready.add(input.device);
            }
        }
        return group.inputs.size();
    }

    private int evaluateNextDevice() {
        SignalDevice device = ready.removeFirst();
        if (device.removed || device.failed) {
            return 1;
        }
        RuntimeException failure = null;
        try {
            device.logic.evaluate(device.access);
        } catch (RuntimeException e) {
            failure = e;
            device.failed = true;
            device.ports.forEach(Port::stop);
        } catch (Error e) {
            // Drop partial results, so that the engine stays usable if the caller handles this.
            device.ports.forEach(Port::dropWritten);
            throw e;
        }
        for (Port port : device.ports) {
            if (port.written) {
                if (Objects.equals(port.value, port.staged)) {
                    port.dropWritten();
                } else {
                    writtenOutputs.add(port);
                }
            }
        }
        if (failure != null) {
            device.logic.failed(failure);
        }
        return 1 + device.ports.size() + device.logic.work();
    }

    private void requirePresent(SignalNode node) {
        requirePresent(node.engine, node.removed);
    }

    private void requirePresent(SignalDevice device) {
        requirePresent(device.engine, device.removed);
    }

    private void requirePresent(SignalEngine owner, boolean removed) {
        if (owner != this) {
            throw new IllegalArgumentException("Belongs to a different engine");
        }
        if (removed) {
            throw new IllegalArgumentException("Has been removed");
        }
    }
}
