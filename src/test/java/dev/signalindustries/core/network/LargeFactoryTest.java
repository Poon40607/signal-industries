package dev.signalindustries.core.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import dev.signalindustries.benchmark.Factory;
import dev.signalindustries.benchmark.FactoryLayout;
import dev.signalindustries.benchmark.FactoryLayout.Block;
import dev.signalindustries.benchmark.FactoryLayout.Kind;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Takes a factory with 10,000 cables, 500 devices and feedback loops apart and compares every
 * signal on every channel with {@link Model} after every step.
 */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class LargeFactoryTest {
    /** Half of the limit that the mod uses in a world, because changes at the same time add up. */
    private static final int WORK_PER_TICK = 10_000;
    private static final int LOOP_CHANNEL = 8;

    private final FactoryLayout layout = new FactoryLayout(10_000, 500);
    private final Block center = layout.center();

    @Test
    void theFactoryIsAsLargeAsPromised() {
        assertEquals(10_000, layout.blocks().stream().filter(b -> b.kind() == Kind.CABLE).count());
        assertEquals(500, layout.blocks().stream().filter(b -> b.kind() != Kind.CABLE).count());
        assertEquals(100, layout.blocks().stream().filter(b -> b.kind() == Kind.LOGIC).count());

        Run run = new Run(layout.blocks(), WORK_PER_TICK);
        run.steps(1);
        assertEquals(List.of(10_000), run.cablesByNetwork(), "all cables are connected");
        assertTrue(run.factory.nodes(center).getFirst().network().fragments.size() > 100);
    }

    /** Work is counted and not timed, so this gives the same result on every machine. */
    @Test
    void everyChangeTakesOnlyOneTick() {
        Run run = new Run(layout.blocks(), WORK_PER_TICK);
        run.steps(5);
        List<Block> chunk = run.factory.chunk(1, 0);
        Block inCableLoop = layout.blocks().stream().filter(b -> b.x() == 12 && b.z() == 4).findFirst().orElseThrow();

        run.remove(center);
        assertEquals(1, run.step(), "ticks to split");
        run.place(center);
        assertEquals(1, run.step(), "ticks to repair");
        run.remove(inCableLoop);
        assertEquals(1, run.step(), "ticks to cut a loop");
        run.place(inCableLoop);
        run.step();
        chunk.forEach(run::remove);
        assertEquals(1, run.step(), "ticks to unload a chunk");
        chunk.forEach(run::place);
        assertEquals(1, run.step(), "ticks to load a chunk");
    }

    @Test
    void removingTheCenterLeavesFourIndependentFactories() {
        Run run = new Run(layout.blocks(), WORK_PER_TICK);
        run.steps(20);
        assertEquals(1, run.loopSignals().size(), "the arms share their feedback loops");

        run.remove(center);
        run.step();
        assertEquals(List.of(2499, 2500, 2500, 2500), run.cablesByNetwork());
        Set<Integer> before = run.loopSignals();
        run.steps(20);
        assertEquals(FactoryLayout.ARMS, run.loopSignals().size(), "each arm runs its own feedback loops");
        assertNotEquals(before, run.loopSignals(), "the feedback loops keep running");

        run.place(center);
        run.steps(20);
        assertEquals(List.of(10_000), run.cablesByNetwork());
        assertEquals(1, run.loopSignals().size());
    }

    /**
     * Chunks unload and load, also with the center missing, while cables break. The blocks are placed
     * in a random order, which must not matter.
     */
    @ParameterizedTest
    @CsvSource({"1, 10000", "2, 10000", "3, 700", "4, 10000000"})
    void survivesChunksThatComeAndGo(int seed, int maxWork) {
        Random random = new Random(seed);
        List<Block> blocks = new ArrayList<>(layout.blocks());
        Collections.shuffle(blocks, random);
        Run run = new Run(blocks, maxWork);
        Map<Integer, List<Block>> unloaded = new HashMap<>();
        for (int i = 0; i < 40; i++) {
            for (int edits = random.nextInt(4); edits > 0; edits--) {
                // Mostly near the center, where the chunks connect the arms.
                int chunk = random.nextInt(random.nextBoolean() ? 9 : 100);
                int x = chunk < 9 ? chunk % 3 - 1 : chunk % 10 - 5;
                int z = chunk < 9 ? chunk / 3 - 1 : chunk / 10 - 5;
                List<Block> stored = unloaded.remove(x * 100 + z);
                if (stored != null) {
                    stored.forEach(run::place);
                } else {
                    stored = run.factory.chunk(x, z).stream().filter(run.model.placed::contains).toList();
                    stored.forEach(run::remove);
                    unloaded.put(x * 100 + z, stored);
                }
            }
            Block broken = random.nextInt(4) == 0 ? center : blocks.get(random.nextInt(blocks.size()));
            if (run.model.placed.contains(broken)) {
                run.remove(broken);
            }
            run.step();
        }
        unloaded.values().forEach(stored -> stored.forEach(run::place));
        run.steps(10);
    }

    /** An engine and its model, with the same changes to both. */
    private final class Run {
        final SignalEngine engine = new SignalEngine();
        final Factory factory;
        final Model model = new Model();
        private final int maxWork;

        Run(List<Block> blocks, int maxWork) {
            this.maxWork = maxWork;
            factory = new Factory(engine, blocks);
            blocks.forEach(model::place);
        }

        void place(Block block) {
            factory.place(block);
            model.place(block);
        }

        void remove(Block block) {
            factory.remove(block);
            model.remove(block);
        }

        void steps(int count) {
            for (int i = 0; i < count; i++) {
                step();
            }
        }

        /** Returns the number of ticks. */
        int step() {
            int ticks = 1;
            while (!engine.tick(maxWork)) {
                ticks++;
            }
            model.step();
            Set<SignalNode> all = new LinkedHashSet<>();
            for (Block block : model.placed) {
                List<SignalNode> nodes = factory.nodes(block);
                all.addAll(nodes);
                for (int side = 0; side < nodes.size(); side++) {
                    for (int channel = 0; channel < SignalEngine.CHANNELS; channel++) {
                        int expected = model.signal(block, side, channel);
                        int actual = nodes.get(side).signal(channel).value();
                        if (expected != actual) {
                            fail(block + ", side " + side + ", channel " + channel + ": expected " + expected
                                + " but was " + actual);
                        }
                    }
                }
            }
            GraphInvariants.check(all);
            return ticks;
        }

        /** How many cables each network has, in ascending order. */
        List<Integer> cablesByNetwork() {
            Map<SignalNetwork, Integer> cables = new HashMap<>();
            for (Block block : model.placed) {
                if (block.kind() == Kind.CABLE) {
                    cables.merge(factory.nodes(block).getFirst().network(), 1, Integer::sum);
                }
            }
            return cables.values().stream().sorted().toList();
        }

        /** The different values that the cables have on one of the feedback channels. */
        Set<Integer> loopSignals() {
            Set<Integer> values = new HashSet<>();
            for (Block block : model.placed) {
                if (block.kind() == Kind.CABLE && block != center) {
                    values.add(factory.nodes(block).getFirst().signal(LOOP_CHANNEL).value());
                }
            }
            return values;
        }
    }

    /**
     * Calculates the signals from the positions of the blocks alone. It finds connected blocks with
     * disjoint sets instead of a search, and starts from nothing in every step.
     */
    private static final class Model {
        final Set<Block> placed = new LinkedHashSet<>();
        /** What each device drives from the next step on. */
        private final Map<Block, Integer> outputs = new HashMap<>();

        /** The number of the first node of each block. Cables have one node and devices one for each side. */
        private final Map<Block, Integer> firstNodes = new HashMap<>();
        private int[] parents;
        private int[][] signals;

        void place(Block block) {
            placed.add(block);
            outputs.put(block, 0);
        }

        void remove(Block block) {
            placed.remove(block);
            outputs.remove(block);
        }

        void step() {
            findNetworks();
            signals = new int[parents.length][];
            for (Block block : placed) {
                for (int side = 0; side < sides(block); side++) {
                    int[] network = network(block, side);
                    if (isPort(block, side, PortSpec.Direction.OUTPUT)) {
                        int channel = Factory.port(block, side).channel();
                        network[channel] = Math.max(network[channel], outputs.get(block));
                    }
                }
            }
            for (Block block : placed) {
                int input = 0;
                for (int side = 0; side < sides(block); side++) {
                    if (isPort(block, side, PortSpec.Direction.INPUT)) {
                        input = Math.max(input, signal(block, side, Factory.port(block, side).channel()));
                    }
                }
                outputs.put(block, Factory.output(block, input));
            }
        }

        int signal(Block block, int side, int channel) {
            return network(block, side)[channel];
        }

        private int[] network(Block block, int side) {
            int root = root(node(block, side));
            if (signals[root] == null) {
                signals[root] = new int[SignalEngine.CHANNELS];
            }
            return signals[root];
        }

        private void findNetworks() {
            firstNodes.clear();
            Map<List<Integer>, Block> positions = new HashMap<>();
            int count = 0;
            for (Block block : placed) {
                positions.put(List.of(block.x(), block.z()), block);
                firstNodes.put(block, count);
                count += sides(block);
            }
            parents = IntStream.range(0, count).toArray();
            for (Block block : placed) {
                // Side 5 is east and touches side 4 of the neighbour. Side 3 is south and touches side 2.
                Block east = positions.get(List.of(block.x() + 1, block.z()));
                if (east != null) {
                    parents[root(node(block, 5))] = root(node(east, 4));
                }
                Block south = positions.get(List.of(block.x(), block.z() + 1));
                if (south != null) {
                    parents[root(node(block, 3))] = root(node(south, 2));
                }
            }
        }

        private int root(int node) {
            while (parents[node] != node) {
                parents[node] = parents[parents[node]];
                node = parents[node];
            }
            return node;
        }

        private int node(Block block, int side) {
            return firstNodes.get(block) + (block.kind() == Kind.CABLE ? 0 : side);
        }

        private static int sides(Block block) {
            return block.kind() == Kind.CABLE ? 1 : Factory.SIDES;
        }

        private static boolean isPort(Block block, int side, PortSpec.Direction direction) {
            return block.kind() != Kind.CABLE && Factory.port(block, side).direction() == direction;
        }
    }
}
