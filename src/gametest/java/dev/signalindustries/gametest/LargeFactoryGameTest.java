package dev.signalindustries.gametest;

import static dev.signalindustries.gametest.TestWorld.assertLoaded;
import static dev.signalindustries.gametest.TestWorld.assertTicking;
import static dev.signalindustries.gametest.TestWorld.device;
import static dev.signalindustries.gametest.TestWorld.remoteChunk;

import dev.signalindustries.benchmark.FactoryLayout;
import dev.signalindustries.benchmark.FactoryLayout.Block;
import dev.signalindustries.benchmark.FactoryLayout.Kind;
import dev.signalindustries.block.ControllerBlockEntity;
import dev.signalindustries.block.LevelDeviceBlock;
import dev.signalindustries.block.SignalDeviceBlock;
import dev.signalindustries.block.TerminalBlockEntity;
import dev.signalindustries.core.plc.Channels;
import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.signal.LevelSignals;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds a factory with 10,000 cables and 500 devices from real blocks, spread over about 100
 * chunks, and breaks the cable in its center.
 *
 * <p>The logic devices are controllers. Their programs form feedback loops that change every signal
 * in every step, as in {@link dev.signalindustries.benchmark.Factory}.
 */
public final class LargeFactoryGameTest implements FabricGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(LargeFactoryGameTest.class);
    private static final int CHANNELS = 8;
    private static final int LEVELS_PER_ARM = 3;
    /** One for the engine and one for the block tick of the output, and one because of the order within a tick. */
    private static final int MAX_DELAY = 3;
    /** How long the feedback loops are compared after each change. */
    private static final int LOOP_TICKS = 40;

    private final List<Block> blocks = new FactoryLayout(10_000, 500).blocks();
    private final List<Block> outputs = blocks.stream().filter(b -> b.kind() == Kind.RECEIVER).toList();
    /** The first cable of each arm. */
    private final Block[] cables = IntStream.range(0, FactoryLayout.ARMS)
        .mapToObj(arm -> blocks.stream().filter(b -> b.kind() == Kind.CABLE && b.arm() == arm).findFirst().orElseThrow())
        .toArray(Block[]::new);
    private final List<Block> logic = blocks.stream().filter(b -> b.kind() == Kind.LOGIC).toList();

    @GameTest(template = EMPTY_STRUCTURE, batch = "largeFactory", timeoutTicks = 20_000)
    public void breakingTheCenterOfALargeFactory(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos center = remoteChunk(helper, 7000).getBlockAt(8, 200, 8);
        Set<ChunkPos> chunks = blocks.stream().map(b -> new ChunkPos(at(center, b))).collect(Collectors.toSet());
        long[] start = new long[1];
        int[][][] loops = new int[1][][];

        chunks.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, true));
        helper.startSequence()
            .thenWaitUntil(() -> chunks.forEach(chunk -> assertTicking(helper, chunk.getWorldPosition())))
            .thenExecute(() -> blocks.forEach(b -> level.setBlockAndUpdate(at(center, b), state(b))))
            .thenExecute(() -> logic.forEach(b ->
                ((ControllerBlockEntity) level.getBlockEntity(at(center, b))).setSource(program(b))))
            // It shares its cable with the center, so it loses all devices when that breaks.
            .thenExecute(() -> level.setBlockAndUpdate(center.above(), ModBlocks.SCADA_TERMINAL.defaultBlockState()))
            .thenWaitUntil(() -> assertOutputs(helper, center, false))
            // Programs start a little later than the other devices.
            .thenIdle(40)
            .thenExecuteFor(LOOP_TICKS, () -> loops[0] = assertLoopsRun(helper, center, false, loops[0]))
            .thenWaitUntil(() -> assertTerminal(helper, center, false))

            .thenExecute(() -> start[0] = helper.getTick())
            .thenExecute(() -> level.destroyBlock(center, false))
            .thenWaitUntil(() -> assertOutputs(helper, center, true))
            .thenExecute(() -> assertDelay(helper, "split", start[0], chunks.size()))
            .thenExecute(() -> loops[0] = null)
            .thenExecuteFor(LOOP_TICKS, () -> loops[0] = assertLoopsRun(helper, center, true, loops[0]))
            .thenWaitUntil(() -> assertTerminal(helper, center, true))

            // The chunks unload and load in any order. The outputs must end up right and not just keep their old level.
            .thenExecute(() -> chunks.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false)))
            .thenWaitUntil(() -> blocks.forEach(b -> assertLoaded(helper, at(center, b), false)))
            .thenExecute(() -> chunks.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, true)))
            .thenWaitUntil(() -> chunks.forEach(chunk -> assertTicking(helper, chunk.getWorldPosition())))
            .thenIdle(40)
            .thenExecute(() -> assertOutputs(helper, center, true))
            .thenExecute(() -> loops[0] = null)
            .thenExecuteFor(LOOP_TICKS, () -> loops[0] = assertLoopsRun(helper, center, true, loops[0]))

            .thenExecute(() -> start[0] = helper.getTick())
            .thenExecute(() -> level.setBlockAndUpdate(center, ModBlocks.SIGNAL_CABLE.defaultBlockState()))
            .thenWaitUntil(() -> assertOutputs(helper, center, false))
            .thenExecute(() -> assertDelay(helper, "repair", start[0], chunks.size()))
            .thenExecute(() -> loops[0] = null)
            .thenExecuteFor(LOOP_TICKS, () -> loops[0] = assertLoopsRun(helper, center, false, loops[0]))
            .thenWaitUntil(() -> assertTerminal(helper, center, false))
            .thenExecute(() -> chunks.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false)))
            // The tests of another batch must not wait for all this work.
            .thenWaitUntil(() -> blocks.forEach(b -> assertLoaded(helper, at(center, b), false)))
            .thenIdle(20)
            .thenSucceed();
    }

    private void assertTerminal(GameTestHelper helper, BlockPos center, boolean split) {
        TerminalBlockEntity terminal = (TerminalBlockEntity) helper.getLevel().getBlockEntity(center.above());
        Set<Long> expected = split ? Set.of() : blocks.stream().filter(b -> b.kind() != Kind.CABLE)
            .map(b -> at(center, b).asLong()).collect(Collectors.toSet());
        helper.assertTrue(Set.copyOf(terminal.devices()).equals(expected),
            "the terminal knows " + terminal.devices().size() + " of " + expected.size() + " devices");
    }

    private static BlockPos at(BlockPos center, Block block) {
        return center.offset(block.x(), 0, block.z());
    }

    private static BlockState state(Block block) {
        return switch (block.kind()) {
            case CABLE -> ModBlocks.SIGNAL_CABLE.defaultBlockState();
            case SOURCE -> device(ModBlocks.SIGNAL_TEST_BLOCK, power(block), channel(block));
            case RECEIVER -> device(ModBlocks.REDSTONE_OUTPUT, 0, channel(block));
            case LOGIC -> ModBlocks.PROGRAMMABLE_CONTROLLER.defaultBlockState();
        };
    }

    /** Reads one of the channels 8 to 15 and writes to the next one. */
    private static String program(Block block) {
        int input = channel(block).getId();
        return "input in = " + Channels.NAMES.get(CHANNELS + input)
            + "\noutput out = " + Channels.NAMES.get(CHANNELS + (input + 1) % CHANNELS)
            + "\nout = (in * 31 + " + block.number() + " * 257 + 1) mod 65536";
    }

    private static DyeColor channel(Block block) {
        return DyeColor.byId(block.number() / FactoryLayout.ARMS % CHANNELS);
    }

    /** Each arm has stronger sources than the one before, so that a split changes the outputs of all arms but one. */
    private static int power(Block source) {
        return 1 + source.arm() * LEVELS_PER_ARM + source.number() / FactoryLayout.ARMS % LEVELS_PER_ARM;
    }

    private void assertOutputs(GameTestHelper helper, BlockPos center, boolean split) {
        int[][] expected = new int[FactoryLayout.ARMS][CHANNELS];
        for (Block source : blocks) {
            if (source.kind() == Kind.SOURCE) {
                for (int arm = 0; arm < FactoryLayout.ARMS; arm++) {
                    if (!split || arm == source.arm()) {
                        int channel = channel(source).getId();
                        expected[arm][channel] = Math.max(expected[arm][channel], power(source));
                    }
                }
            }
        }
        for (Block output : outputs) {
            BlockPos pos = at(center, output);
            assertLoaded(helper, pos, true);
            helper.assertValueEqual(helper.getLevel().getBlockState(pos).getValue(LevelDeviceBlock.POWER),
                expected[output.arm()][channel(output).getId()], "output at " + pos);
        }
    }

    /**
     * Compares the signals of all feedback loops with what follows from those of the previous tick.
     *
     * @param before the signals one tick ago by arm and channel, or null in the first tick
     * @return the signals of this tick
     */
    private int[][] assertLoopsRun(GameTestHelper helper, BlockPos center, boolean split, int[][] before) {
        int[][] now = new int[FactoryLayout.ARMS][CHANNELS];
        for (int arm = 0; arm < FactoryLayout.ARMS; arm++) {
            BlockPos cable = at(center, cables[arm]);
            assertLoaded(helper, cable, true);
            for (int channel = 0; channel < CHANNELS; channel++) {
                now[arm][channel] = LevelSignals.of(helper.getLevel()).part(cable)
                    .node(Direction.UP).signal(CHANNELS + channel).value();
            }
        }
        if (before != null) {
            int[][] expected = new int[FactoryLayout.ARMS][CHANNELS];
            for (Block controller : logic) {
                int input = channel(controller).getId();
                int output = (input + 1) % CHANNELS;
                int value = (before[controller.arm()][input] * 31 + controller.number() * 257 + 1) % 65_536;
                for (int arm = 0; arm < FactoryLayout.ARMS; arm++) {
                    if (!split || arm == controller.arm()) {
                        expected[arm][output] = Math.max(expected[arm][output], value);
                    }
                }
            }
            helper.assertValueEqual(Arrays.deepToString(now), Arrays.deepToString(expected), "signals of the feedback loops");
            helper.assertFalse(Arrays.deepEquals(now, before), "the feedback loops stand still");
        }
        return now;
    }

    private static void assertDelay(GameTestHelper helper, String change, long start, int chunks) {
        long ticks = helper.getTick() - start;
        LOGGER.info("Large factory in {} chunks: all outputs were right {} ticks after the {}", chunks, ticks, change);
        helper.assertTrue(ticks <= MAX_DELAY, "the " + change + " took " + ticks + " ticks");
    }
}
