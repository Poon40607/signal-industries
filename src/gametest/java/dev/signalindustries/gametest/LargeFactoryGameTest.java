package dev.signalindustries.gametest;

import static dev.signalindustries.gametest.TestWorld.assertLoaded;
import static dev.signalindustries.gametest.TestWorld.assertTicking;
import static dev.signalindustries.gametest.TestWorld.device;
import static dev.signalindustries.gametest.TestWorld.remoteChunk;

import dev.signalindustries.benchmark.FactoryLayout;
import dev.signalindustries.benchmark.FactoryLayout.Block;
import dev.signalindustries.benchmark.FactoryLayout.Kind;
import dev.signalindustries.block.LevelDeviceBlock;
import dev.signalindustries.block.SignalDeviceBlock;
import dev.signalindustries.registry.ModBlocks;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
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
 * <p>The mod has no block yet that calculates with signals, so temperature sensors take the place of
 * the logic devices. Feedback loops are tested without Minecraft in LargeFactoryTest.
 */
public final class LargeFactoryGameTest implements FabricGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(LargeFactoryGameTest.class);
    private static final int CHANNELS = 8;
    private static final int LEVELS_PER_ARM = 3;
    /** One for the engine and one for the block tick of the output, and one because of the order within a tick. */
    private static final int MAX_DELAY = 3;

    private final List<Block> blocks = new FactoryLayout(10_000, 500).blocks();
    private final List<Block> outputs = blocks.stream().filter(b -> b.kind() == Kind.RECEIVER).toList();

    @GameTest(template = EMPTY_STRUCTURE, batch = "largeFactory", timeoutTicks = 4000)
    public void breakingTheCenterOfALargeFactory(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos center = remoteChunk(helper, 7000).getBlockAt(8, 200, 8);
        Set<ChunkPos> chunks = blocks.stream().map(b -> new ChunkPos(at(center, b))).collect(Collectors.toSet());
        long[] start = new long[1];

        chunks.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, true));
        helper.startSequence()
            .thenWaitUntil(() -> chunks.forEach(chunk -> assertTicking(helper, chunk.getWorldPosition())))
            .thenExecute(() -> blocks.forEach(b -> level.setBlockAndUpdate(at(center, b), state(b))))
            .thenWaitUntil(() -> assertOutputs(helper, center, false))

            .thenExecute(() -> start[0] = helper.getTick())
            .thenExecute(() -> level.destroyBlock(center, false))
            .thenWaitUntil(() -> assertOutputs(helper, center, true))
            .thenExecute(() -> assertDelay(helper, "split", start[0], chunks.size()))

            // The chunks unload and load in any order. The outputs must end up right and not just keep their old level.
            .thenExecute(() -> chunks.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false)))
            .thenWaitUntil(() -> blocks.forEach(b -> assertLoaded(helper, at(center, b), false)))
            .thenExecute(() -> chunks.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, true)))
            .thenWaitUntil(() -> chunks.forEach(chunk -> assertTicking(helper, chunk.getWorldPosition())))
            .thenIdle(40)
            .thenExecute(() -> assertOutputs(helper, center, true))

            .thenExecute(() -> start[0] = helper.getTick())
            .thenExecute(() -> level.setBlockAndUpdate(center, ModBlocks.SIGNAL_CABLE.defaultBlockState()))
            .thenWaitUntil(() -> assertOutputs(helper, center, false))
            .thenExecute(() -> assertDelay(helper, "repair", start[0], chunks.size()))
            .thenExecute(() -> chunks.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false)))
            .thenSucceed();
    }

    private static BlockPos at(BlockPos center, Block block) {
        return center.offset(block.x(), 0, block.z());
    }

    private static BlockState state(Block block) {
        return switch (block.kind()) {
            case CABLE -> ModBlocks.SIGNAL_CABLE.defaultBlockState();
            case SOURCE -> device(ModBlocks.SIGNAL_TEST_BLOCK, power(block), channel(block));
            case RECEIVER -> device(ModBlocks.REDSTONE_OUTPUT, 0, channel(block));
            case LOGIC -> ModBlocks.TEMPERATURE_SENSOR.defaultBlockState()
                .setValue(SignalDeviceBlock.CHANNEL, DyeColor.byId(CHANNELS + channel(block).getId()));
        };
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

    private static void assertDelay(GameTestHelper helper, String change, long start, int chunks) {
        long ticks = helper.getTick() - start;
        LOGGER.info("Large factory in {} chunks: all outputs were right {} ticks after the {}", chunks, ticks, change);
        helper.assertTrue(ticks <= MAX_DELAY, "the " + change + " took " + ticks + " ticks");
    }
}
