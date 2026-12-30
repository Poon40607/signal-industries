package dev.signalindustries.core.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Builds and edits random circuits, including many feedback loops, and compares every signal after
 * every step with {@link Model}, which recomputes everything from scratch and shares no code with
 * the engine. The model knows nothing about regions, so running with one, a few and many regions
 * shows that they do not change results. Running with tiny work limits shows the same for overload.
 */
// In a separate thread, because an engine that makes no progress would never return.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class SignalEngineModelTest {
    private static final int CIRCUITS = 60;
    private static final int STEPS = 80;
    private static final int[] CHANNELS = {0, 7, 15};
    private static final int NO_SIGNAL = -1;

    @ParameterizedTest
    @CsvSource({"1, 1", "1, 4", "1, 1000", "13, 1", "13, 4", "13, 1000", "1000000, 1", "1000000, 4", "1000000, 1000"})
    void matchesTheModel(int maxWork, int regions) {
        int changes = 0;
        for (int seed = 0; seed < CIRCUITS; seed++) {
            changes += runCircuit(new Random(seed), maxWork, regions, "seed " + seed);
        }
        assertTrue(changes > CIRCUITS * STEPS, "circuits were too quiet to test anything: " + changes);
    }

    private static int runCircuit(Random random, int maxWork, int regions, String label) {
        SignalEngine engine = new SignalEngine();
        Model model = new Model();
        Map<SignalNode, List<Integer>> previous = new HashMap<>();
        int changes = 0;
        for (int step = 0; step < STEPS; step++) {
            int edits = step == 0 ? 60 : random.nextInt(4);
            for (int i = 0; i < edits; i++) {
                edit(random, engine, model, regions);
            }
            while (!engine.tick(maxWork)) {
                // The step continues in the next tick.
            }
            model.step();
            GraphInvariants.check(model.nodes);
            for (SignalNode node : model.nodes) {
                List<Integer> actual = new ArrayList<>();
                List<Integer> expected = new ArrayList<>();
                for (int channel : CHANNELS) {
                    actual.add(node.hasSignal(channel) ? node.signal(channel).value() : NO_SIGNAL);
                    assertTrue(node.hasSignal(channel) || node.signal(channel).value() == 0);
                    expected.add(model.signal(node, channel));
                }
                assertEquals(expected, actual, label + ", step " + step);
                if (!actual.equals(previous.put(node, actual))) {
                    changes++;
                }
            }
        }
        return changes;
    }

    private static void edit(Random random, SignalEngine engine, Model model, int regions) {
        if (regions > 1 && random.nextInt(60) == 0) {
            unload(random.nextInt(regions), engine, model);
            return;
        }
        switch (random.nextInt(10)) {
            case 0, 1, 2 -> {
                SignalNode cable = engine.addCable(random.nextInt(regions));
                model.nodes.add(cable);
                connect(engine, model, cable, pick(random, model.nodes));
            }
            case 3, 4 -> addDevice(random, engine, model, regions);
            case 5, 6 -> connect(engine, model, pick(random, model.nodes), pick(random, model.nodes));
            case 7 -> {
                if (!model.edges.isEmpty()) {
                    Edge edge = pick(random, model.edges);
                    engine.disconnect(edge.a, edge.b);
                    model.edges.remove(edge);
                }
            }
            case 8 -> {
                SignalNode node = pick(random, model.nodes);
                if (node != null && !(node instanceof Port)) {
                    engine.removeCable(node);
                    model.removeNode(node);
                }
            }
            default -> {
                ModelDevice device = pick(random, model.devices);
                if (device != null && random.nextBoolean()) {
                    device.offset = random.nextInt(65_536);
                    engine.wake(device.handle);
                } else if (device != null) {
                    engine.removeDevice(device.handle);
                    device.handle.ports.forEach(model::removeNode);
                    model.devices.remove(device);
                }
            }
        }
    }

    /** What the world does with the blocks of a chunk that is unloaded. */
    private static void unload(int region, SignalEngine engine, Model model) {
        for (ModelDevice device : List.copyOf(model.devices)) {
            if (device.region == region) {
                engine.removeDevice(device.handle);
                device.handle.ports.forEach(model::removeNode);
                model.devices.remove(device);
            }
        }
        for (SignalNode node : List.copyOf(model.nodes)) {
            if (node.region == region) {
                engine.removeCable(node);
                model.removeNode(node);
            }
        }
    }

    private static void addDevice(Random random, SignalEngine engine, Model model, int regions) {
        PortSpec[] specs = new PortSpec[1 + random.nextInt(4)];
        for (int i = 0; i < specs.length; i++) {
            int channel = CHANNELS[random.nextInt(CHANNELS.length)];
            specs[i] = random.nextBoolean() ? PortSpec.input(channel) : PortSpec.output(channel);
        }
        ModelDevice device = new ModelDevice(specs, random.nextInt(65_536), random.nextInt(regions));
        device.handle = engine.addDevice(device.region, ports -> {
            int[] inputs = new int[specs.length];
            for (int i = 0; i < specs.length; i++) {
                if (specs[i].direction() == PortSpec.Direction.INPUT) {
                    inputs[i] = ports.hasSignal(i) ? ports.read(i).value() : NO_SIGNAL;
                }
            }
            for (int i = 0; i < specs.length; i++) {
                if (specs[i].direction() == PortSpec.Direction.OUTPUT) {
                    int result = device.compute(inputs, i);
                    if (result == NO_SIGNAL) {
                        ports.stop(i);
                    } else {
                        ports.write(i, new AnalogSignal(result));
                    }
                }
            }
        }, specs);
        model.devices.add(device);
        for (Port port : device.handle.ports) {
            SignalNode neighbour = pick(random, model.nodes);
            model.nodes.add(port);
            connect(engine, model, port, neighbour);
        }
    }

    private static void connect(SignalEngine engine, Model model, SignalNode a, SignalNode b) {
        if (a != null && b != null && a != b) {
            engine.connect(a, b);
            if (!model.edges.contains(new Edge(b, a))) {
                model.edges.add(new Edge(a, b));
            }
        }
    }

    private static <T> T pick(Random random, Set<T> items) {
        return items.isEmpty() ? null : List.copyOf(items).get(random.nextInt(items.size()));
    }

    private record Edge(SignalNode a, SignalNode b) {
    }

    private static final class ModelDevice {
        final PortSpec[] specs;
        final int region;
        int offset;
        SignalDevice handle;
        /** Values driving the network now, and those computed for the next step. */
        int[] driven;
        int[] next;

        ModelDevice(PortSpec[] specs, int offset, int region) {
            this.specs = specs;
            this.region = region;
            this.offset = offset;
            this.driven = new int[specs.length];
            this.next = new int[specs.length];
            Arrays.fill(next, NO_SIGNAL);
        }

        /** Scrambles the inputs, so that a value from the wrong step gives a different result. Often there is none, or 0. */
        int compute(int[] inputs, int port) {
            int hash = offset + port;
            for (int input : inputs) {
                hash = hash * 31 + input;
            }
            return switch (Math.floorMod(hash, 7)) {
                case 0 -> NO_SIGNAL;
                case 1 -> 0;
                default -> Math.floorMod(hash, 65_536);
            };
        }
    }

    private static final class Model {
        final Set<SignalNode> nodes = new LinkedHashSet<>();
        final Set<Edge> edges = new LinkedHashSet<>();
        final Set<ModelDevice> devices = new LinkedHashSet<>();
        private final Map<SignalNode, Integer> groups = new HashMap<>();
        private final Map<List<Integer>, Integer> signals = new HashMap<>();

        void removeNode(SignalNode node) {
            nodes.remove(node);
            edges.removeIf(edge -> edge.a == node || edge.b == node);
        }

        int signal(SignalNode node, int channel) {
            return signals.getOrDefault(List.of(groups.get(node), channel), NO_SIGNAL);
        }

        void step() {
            groups.clear();
            for (SignalNode node : nodes) {
                groups.put(node, groups.size());
            }
            boolean changed = true;
            while (changed) {
                changed = false;
                for (Edge edge : edges) {
                    int lowest = Math.min(groups.get(edge.a), groups.get(edge.b));
                    changed |= groups.put(edge.a, lowest) != lowest;
                    changed |= groups.put(edge.b, lowest) != lowest;
                }
            }

            signals.clear();
            for (ModelDevice device : devices) {
                device.driven = device.next;
                for (int i = 0; i < device.specs.length; i++) {
                    if (device.specs[i].direction() == PortSpec.Direction.OUTPUT) {
                        signals.merge(key(device, i), device.driven[i], Math::max);
                    }
                }
            }
            for (ModelDevice device : devices) {
                int[] inputs = new int[device.specs.length];
                for (int i = 0; i < inputs.length; i++) {
                    if (device.specs[i].direction() == PortSpec.Direction.INPUT) {
                        inputs[i] = signals.getOrDefault(key(device, i), NO_SIGNAL);
                    }
                }
                device.next = new int[inputs.length];
                for (int i = 0; i < inputs.length; i++) {
                    device.next[i] = device.compute(inputs, i);
                }
            }
        }

        private List<Integer> key(ModelDevice device, int port) {
            return List.of(groups.get(device.handle.port(port)), device.specs[port].channel());
        }
    }
}
