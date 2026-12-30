package dev.signalindustries.benchmark;

import dev.signalindustries.benchmark.FactoryLayout.Block;
import dev.signalindustries.benchmark.FactoryLayout.Kind;
import dev.signalindustries.core.network.DeviceLogic;
import dev.signalindustries.core.network.PortSpec;
import dev.signalindustries.core.network.PortSpec.Direction;
import dev.signalindustries.core.network.SignalDevice;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.network.SignalNode;
import dev.signalindustries.core.signal.AnalogSignal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * A {@link FactoryLayout} in a {@link SignalEngine}, connected in the same way as blocks in a world:
 * every block joins its neighbours, and each side of a device is a separate port.
 *
 * <p>Sources and receivers use channels 0 to 7. The logic devices read one of the channels 8 to 15
 * and write to the next one, which closes feedback loops of eight devices in every arm. They
 * scramble the value, so it changes in every step, and one wrong value anywhere spreads.
 */
public final class Factory {
    /** Where the center is inside its 16 x 16 chunk. Chunks are the regions of the engine here. */
    private static final int CENTER_OFFSET = 8;
    static final int DATA_CHANNELS = 8;
    private static final int LOOP_CHANNELS = 8;

    /** The same order as Minecraft's Direction: down, up, north, south, west, east. */
    private static final int[] STEP_X = {0, 0, 0, 0, -1, 1};
    private static final int[] STEP_Z = {0, 0, -1, 1, 0, 0};
    public static final int SIDES = STEP_X.length;

    /** A device's nodes by side. A cable has the same node on all sides. */
    private record Placed(SignalNode[] nodes, SignalDevice device) {
    }

    private final SignalEngine engine;
    private final Map<Long, Placed> index = new HashMap<>();
    private final List<Block> blocks;

    /** @param blocks of a {@link FactoryLayout}, in the order in which they are placed */
    public Factory(SignalEngine engine, List<Block> blocks) {
        this.engine = engine;
        this.blocks = List.copyOf(blocks);
        blocks.forEach(this::place);
    }

    public List<Block> blocks() {
        return blocks;
    }

    /** The blocks in the chunk at this offset from the chunk of the center. */
    public List<Block> chunk(int chunkX, int chunkZ) {
        return blocks.stream().filter(b -> chunk(b.x()) == chunkX && chunk(b.z()) == chunkZ).toList();
    }

    public void place(Block block) {
        long region = key(chunk(block.x()), chunk(block.z()));
        Placed placed = switch (block.kind()) {
            case CABLE -> {
                SignalNode node = engine.addCable(region);
                yield new Placed(new SignalNode[] {node, node, node, node, node, node}, null);
            }
            case SOURCE, RECEIVER, LOGIC -> device(region, block);
        };
        index.put(key(block.x(), block.z()), placed);
        for (int side = 0; side < SIDES; side++) {
            // There is nothing above or below, because the factory is flat.
            Placed neighbour = side < 2 ? null
                : index.get(key(block.x() + STEP_X[side], block.z() + STEP_Z[side]));
            if (neighbour != null) {
                engine.connect(placed.nodes[side], neighbour.nodes[side ^ 1]);
            }
        }
    }

    public void remove(Block block) {
        Placed placed = index.remove(key(block.x(), block.z()));
        if (placed.device == null) {
            engine.removeCable(placed.nodes[0]);
        } else {
            engine.removeDevice(placed.device);
        }
    }

    /** The nodes of a placed block. For a device this is one for each side. */
    public List<SignalNode> nodes(Block block) {
        Placed placed = index.get(key(block.x(), block.z()));
        return placed.device == null ? List.of(placed.nodes[0]) : List.of(placed.nodes);
    }

    private Placed device(long region, Block block) {
        PortSpec[] specs = new PortSpec[SIDES];
        for (int side = 0; side < SIDES; side++) {
            specs[side] = port(block, side);
        }
        SignalDevice device = engine.addDevice(region, ports -> evaluate(ports, specs, block), specs);
        SignalNode[] nodes = new SignalNode[SIDES];
        for (int side = 0; side < SIDES; side++) {
            nodes[side] = device.port(side);
        }
        return new Placed(nodes, device);
    }

    private static void evaluate(DeviceLogic.Ports ports, PortSpec[] specs, Block block) {
        int input = 0;
        for (int side = 0; side < SIDES; side++) {
            if (specs[side].direction() == Direction.INPUT) {
                input = Math.max(input, ports.read(side).value());
            }
        }
        AnalogSignal output = new AnalogSignal(output(block, input));
        for (int side = 0; side < SIDES; side++) {
            if (specs[side].direction() == Direction.OUTPUT) {
                ports.write(side, output);
            }
        }
    }

    /** The port on one side of a device. Logic devices have inputs down, north and west, and outputs on the other sides. */
    public static PortSpec port(Block block, int side) {
        return switch (block.kind()) {
            case SOURCE -> PortSpec.output(inArm(block) % DATA_CHANNELS);
            case RECEIVER -> PortSpec.input(inArm(block) % DATA_CHANNELS);
            case LOGIC -> side % 2 == 0
                ? PortSpec.input(DATA_CHANNELS + inArm(block) % LOOP_CHANNELS)
                : PortSpec.output(DATA_CHANNELS + (inArm(block) + 1) % LOOP_CHANNELS);
            case CABLE -> throw new IllegalArgumentException("A cable has no ports");
        };
    }

    /** What a device writes to its outputs when this is the strongest value on its inputs. */
    public static int output(Block block, int input) {
        int range = AnalogSignal.MAX_VALUE + 1;
        // Sources have different values, not in order of their numbers.
        return block.kind() == Kind.LOGIC ? (input * 31 + block.number() * 257 + 1) % range
            : (block.number() * 7919 + 1) % range;
    }

    /** Blocks are numbered in turn over the arms, so this counts within one arm and gives it every channel. */
    private static int inArm(Block block) {
        return block.number() / FactoryLayout.ARMS;
    }

    /** The signal that the sources should cause on a channel, calculated without the engine. */
    static int strongestSource(List<Block> blocks, int channel, Predicate<Block> connected) {
        return blocks.stream()
            .filter(b -> b.kind() == Kind.SOURCE && port(b, 0).channel() == channel && connected.test(b))
            .mapToInt(b -> output(b, 0)).max().orElse(0);
    }

    private static int chunk(int coordinate) {
        return Math.floorDiv(coordinate + CENTER_OFFSET, 16);
    }

    private static long key(int x, int z) {
        return (long) x << 32 | z & 0xFFFF_FFFFL;
    }
}
