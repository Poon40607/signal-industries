package dev.signalindustries.gametest;

import static dev.signalindustries.gametest.TestWorld.assertLoaded;
import static dev.signalindustries.gametest.TestWorld.assertSignal;
import static dev.signalindustries.gametest.TestWorld.assertTicking;
import static dev.signalindustries.gametest.TestWorld.remoteChunk;
import static dev.signalindustries.gametest.TestWorld.signal;

import dev.signalindustries.block.LevelDeviceBlock;
import dev.signalindustries.block.SensorBlock;
import dev.signalindustries.core.sensor.Temperature;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.registry.ModBlocks;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Runs the sensors in a real dedicated-server world. */
public final class SensorGameTest implements FabricGameTest {
    private static final BlockPos SENSOR = new BlockPos(3, 2, 3);
    /** One measurement and the way through the engine. */
    private static final int SETTLE_TICKS = SensorBlock.SAMPLE_TICKS + 4;

    @GameTest(template = EMPTY_STRUCTURE)
    public void lightSensorFollowsTheLightAboveIt(GameTestHelper helper) {
        // A closed box around the space above the sensor keeps the daylight out.
        BlockPos space = SENSOR.above();
        for (Direction side : Direction.values()) {
            helper.setBlock(space.relative(side), Blocks.STONE);
        }
        helper.setBlock(SENSOR, ModBlocks.LIGHT_SENSOR);
        helper.setBlock(space, Blocks.TORCH);
        helper.startSequence()
            .thenWaitUntil(() -> assertReading(helper, 14 * 4369, 14))
            .thenExecute(() -> helper.setBlock(space, Blocks.REDSTONE_TORCH))
            .thenWaitUntil(() -> assertReading(helper, 7 * 4369, 7))
            .thenExecute(() -> helper.setBlock(space, Blocks.AIR))
            .thenWaitUntil(() -> assertReading(helper, 0, 0))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void soilMoistureSensorReadsTheFarmlandAboveIt(GameTestHelper helper) {
        helper.setBlock(SENSOR, ModBlocks.SOIL_MOISTURE_SENSOR);
        // Using the sensor measures at once. Waiting would give a random tick time to dry the farmland.
        useWithMoisture(helper, 3);
        assertDisplay(helper, 7);
        useWithMoisture(helper, 0);
        assertDisplay(helper, 0);
        useWithMoisture(helper, 7);
        assertDisplay(helper, 15);
        helper.setBlock(SENSOR.above(), Blocks.DIRT);
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertReading(helper, 0, 0))
            .thenExecute(() -> useWithMoisture(helper, 3))
            .thenIdle(2)
            .thenExecute(() -> assertReading(helper, 28_086, 7))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void temperatureSensorReadsTheBiomeAndNearbyBlocks(GameTestHelper helper) {
        helper.setBlock(SENSOR, ModBlocks.TEMPERATURE_SENSOR);
        helper.setBlock(SENSOR.below(), Blocks.STONE);
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertTemperature(helper, 0, 0))
            .thenExecute(() -> helper.setBlock(SENSOR.north(), campfire(false)))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertTemperature(helper, 0, 0))
            .thenExecute(() -> helper.setBlock(SENSOR.north(), campfire(true)))
            .thenExecute(() -> helper.setBlock(SENSOR.below(), Blocks.MAGMA_BLOCK))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertTemperature(helper, 2, 0))
            .thenExecute(() -> helper.setBlock(SENSOR.below(), Blocks.BLUE_ICE))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertTemperature(helper, 1, 1))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void comparatorsReadSensorsButRedstoneDoesNot(GameTestHelper helper) {
        BlockPos comparator = SENSOR.east();
        BlockPos wire = SENSOR.west();
        helper.setBlock(comparator.below(), Blocks.STONE);
        helper.setBlock(wire.below(), Blocks.STONE);
        helper.setBlock(SENSOR, ModBlocks.TEMPERATURE_SENSOR);
        helper.setBlock(comparator, Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.FACING, Direction.WEST));
        helper.setBlock(wire, Blocks.REDSTONE_WIRE);
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                int display = helper.getBlockState(SENSOR).getValue(LevelDeviceBlock.POWER);
                helper.assertTrue(display > 0, "the sensor shows nothing");
                ComparatorBlockEntity entity = helper.getBlockEntity(comparator);
                helper.assertValueEqual(entity.getOutputSignal(), display, "comparator output");
                helper.assertBlockProperty(wire, RedStoneWireBlock.POWER, 0);
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = TestWorld.LOADING_TIMEOUT)
    public void reloadedSensorsContinueWithoutADropout(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = remoteChunk(helper, 4000);
        BlockPos sensor = chunk.getBlockAt(8, 200, 8);
        BlockPos output = sensor.east();
        int expected = temperature(level, sensor, 0, 0).toRedstone();
        Runnable steady = () -> {
            assertLoaded(helper, output, true);
            helper.assertValueEqual(level.getBlockState(output).getValue(LevelDeviceBlock.POWER), expected, "output");
        };
        level.setChunkForced(chunk.x, chunk.z, true);
        level.setBlockAndUpdate(sensor, ModBlocks.TEMPERATURE_SENSOR.defaultBlockState());
        level.setBlockAndUpdate(output, ModBlocks.REDSTONE_OUTPUT.defaultBlockState());
        helper.startSequence()
            .thenWaitUntil(steady)
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, false))
            .thenWaitUntil(() -> assertLoaded(helper, output, false))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, true))
            .thenWaitUntil(() -> assertLoaded(helper, output, true))
            // The engine needs two steps. The output would hide a dropout, so look at the signal itself.
            .thenIdle(2)
            .thenExecuteFor(40, () -> helper.assertTrue(signal(helper, sensor) > 0, "the signal dropped out"))
            .thenExecute(steady)
            // It must also measure again.
            .thenWaitUntil(() -> assertTicking(helper, output))
            .thenExecute(() -> level.setBlockAndUpdate(sensor.above(), Blocks.MAGMA_BLOCK.defaultBlockState()))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> helper.assertValueEqual(level.getBlockState(output).getValue(LevelDeviceBlock.POWER),
                temperature(level, sensor, 1, 0).toRedstone(), "output"))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, false))
            .thenSucceed();
    }

    /** The ids are part of saved worlds. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void newDevicesHaveStableIdsAndDropThemselves(GameTestHelper helper) {
        List<Block> blocks = List.of(ModBlocks.LIGHT_SENSOR, ModBlocks.SOIL_MOISTURE_SENSOR,
            ModBlocks.TEMPERATURE_SENSOR, ModBlocks.FLUID_TANK, ModBlocks.WATER_PUMP);
        List<String> ids = blocks.stream().map(block -> BuiltInRegistries.BLOCK.getKey(block).toString()).toList();
        helper.assertValueEqual(ids, List.of("signal_industries:light_sensor", "signal_industries:soil_moisture_sensor",
            "signal_industries:temperature_sensor", "signal_industries:fluid_tank", "signal_industries:water_pump"), "ids");
        for (Block block : blocks) {
            helper.setBlock(SENSOR, block);
            helper.assertTrue(helper.getBlockState(SENSOR).is(BlockTags.MINEABLE_WITH_PICKAXE), block + " needs a tool");
            helper.getLevel().destroyBlock(helper.absolutePos(SENSOR), true);
            helper.assertItemEntityPresent(block.asItem(), SENSOR, 1.5);
        }
        helper.succeed();
    }

    private static void useWithMoisture(GameTestHelper helper, int moisture) {
        helper.setBlock(SENSOR.above(), Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, moisture));
        helper.useBlock(SENSOR, helper.makeMockPlayer(GameType.SURVIVAL));
    }

    private static BlockState campfire(boolean lit) {
        return Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, lit);
    }

    private static AnalogSignal temperature(ServerLevel level, BlockPos pos, int hot, int cold) {
        return Temperature.toSignal(Temperature.celsius(level.getBiome(pos).value().getBaseTemperature(), hot, cold));
    }

    private static void assertTemperature(GameTestHelper helper, int hot, int cold) {
        AnalogSignal signal = temperature(helper.getLevel(), helper.absolutePos(SENSOR), hot, cold);
        assertReading(helper, signal.value(), signal.toRedstone());
    }

    private static void assertReading(GameTestHelper helper, int signal, int display) {
        assertSignal(helper, SENSOR, signal);
        assertDisplay(helper, display);
    }

    private static void assertDisplay(GameTestHelper helper, int expected) {
        helper.assertBlockProperty(SENSOR, LevelDeviceBlock.POWER, expected);
    }
}
