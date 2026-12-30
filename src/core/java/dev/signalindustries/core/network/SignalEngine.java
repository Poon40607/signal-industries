package dev.signalindustries.core.network;

import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Consumer;

/**
 * Simulates signals on a graph of cables and devices.
 *
 * <p>Connected nodes form a network. On each of its {@value #CHANNELS} channels, a network carries
 * the strongest value that any output drives, or 0. The simulation advances in steps: devices read
 * the values of the current step, and what they write takes effect in the next one. Every pass
 * through a device therefore takes exactly one step. That defines feedback loops, and it makes the
 * result independent of the order in which devices run.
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
    private enum Phase { TOPOLOGY, REBUILD, OUTPUTS, RESOLVE, EVALUATE, DONE }

    private final NetworkGraph graph = new NetworkGraph();
    private Phase phase = Phase.DONE;
    private boolean ticking;

    private final Deque<Runnable> edits = new ArrayDeque<>();
    /** Edits that belong to the current step. Later ones wait for the next step. */
    private int editsInStep;

    private final Deque<Port> writtenOutputs = new ArrayDeque<>();
    private final Deque<SignalNetwork.Channel> unresolved = new ArrayDeque<>();
    private final Consumer<SignalNetwork> onNetworkBuilt = this::resolveAllChannels;

    private SignalNetwork.Channel resolving;
    private int resolveCursor;
    private AnalogSignal strongest;

    /** Devices to evaluate in the current step. */
    private LinkedHashSet<SignalDevice> ready = new LinkedHashSet<>();
    /** Devices to evaluate in the next step. */
    private LinkedHashSet<SignalDevice> woken = new LinkedHashSet<>();

    public SignalNode addCable() {
        SignalNode cable = new SignalNode(this);
        edits.add(() -> graph.add(cable));
        return cable;
    }

    public SignalDevice addDevice(DeviceLogic logic, PortSpec... ports) {
        SignalDevice device = new SignalDevice(this, logic, List.of(ports));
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
     *     exceeded by the size of the last item: one node's connections or one device's ports.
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
                    remaining -= doNextItem();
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
            case RESOLVE -> resolving != null || !unresolved.isEmpty();
            case EVALUATE -> !ready.isEmpty();
            case DONE -> false;
        };
    }

    private int doNextItem() {
        return switch (phase) {
            case TOPOLOGY -> applyNextEdit();
            case REBUILD -> graph.rebuildNext(onNetworkBuilt);
            case OUTPUTS -> applyNextOutput();
            case RESOLVE -> resolveNextPort();
            case EVALUATE -> evaluateNextDevice();
            case DONE -> throw new IllegalStateException();
        };
    }

    private int applyNextEdit() {
        editsInStep--;
        edits.remove().run();
        return 1;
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
        port.staged = null;
        if (port.network != null) {
            resolveLater(port.network.channels[port.spec.channel()]);
        }
        return 1;
    }

    /** Visits all outputs of a channel to find the strongest, then hands the result to its inputs. */
    private int resolveNextPort() {
        if (resolving == null) {
            resolving = unresolved.remove();
            resolving.queued = false;
            resolveCursor = 0;
            strongest = AnalogSignal.ZERO;
        }
        int outputs = resolving.outputs.size();
        if (resolveCursor < outputs) {
            strongest = strongest.max(resolving.outputs.get(resolveCursor).value);
        } else {
            resolving.value = strongest;
            if (resolveCursor - outputs < resolving.inputs.size()) {
                deliver(resolving.inputs.get(resolveCursor - outputs), strongest);
            } else {
                resolving = null;
            }
        }
        resolveCursor++;
        return 1;
    }

    private void deliver(Port input, AnalogSignal value) {
        if (!input.value.equals(value)) {
            input.value = value;
            ready.add(input.device);
        }
    }

    private int evaluateNextDevice() {
        SignalDevice device = ready.removeFirst();
        if (device.removed) {
            return 1;
        }
        try {
            device.logic.evaluate(device.access);
        } catch (RuntimeException | Error e) {
            // Drop partial results, so that the engine stays usable if the caller handles this.
            device.ports.forEach(port -> port.staged = null);
            throw e;
        }
        for (Port port : device.ports) {
            if (port.value.equals(port.staged)) {
                port.staged = null;
            } else if (port.staged != null) {
                writtenOutputs.add(port);
            }
        }
        return 1 + device.ports.size();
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
