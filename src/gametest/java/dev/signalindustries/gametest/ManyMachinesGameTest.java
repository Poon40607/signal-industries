package dev.signalindustries.gametest;

import static dev.signalindustries.gametest.TestWorld.assertLoaded;
import static dev.signalindustries.gametest.TestWorld.assertTicking;
import static dev.signalindustries.gametest.TestWorld.device;
import static dev.signalindustries.gametest.TestWorld.remoteChunk;

import dev.signalindustries.block.FluidTankBlockEntity;
import dev.signalindustries.block.WaterPumpBlock;
import dev.signalindustries.core.scada.Status;
import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.signal.LevelSignals;
import dev.signalindustries.signal.ObservedPart;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.material.Fluids;

/**
 * A plant with 1,000 machines and sensors that all work in every tick, which the factory of {@link ManyPlayersGameTest}
 * does not have. Four pumps move the water of four tanks around in a circle, so they never stop.
 *
 * <p>Writes the times into the log, because they depend on the computer. Checks that no water gets lost and that every
 * pump keeps running. See docs/benchmarks/release.md.
 */
public final class ManyMachinesGameTest implements FabricGameTest {
    private static final int CIRCLES = 90;
    private static final int CIRCLES_PER_ROW = 10;
    private static final int SIZE = 5;
    private static final int SENSORS = 190;
    private static final long WATER = 8 * FluidConstants.BUCKET;
    private static final int WARM_UP_TICKS = 300;
    private static final int MEASURED_TICKS = 1_200;

    private final List<BlockPos> tanks = new ArrayList<>();
    private final List<BlockPos> pumps = new ArrayList<>();
    private final List<BlockPos> others = new ArrayList<>();

    @GameTest(template = EMPTY_STRUCTURE, batch = "manyMachines", timeoutTicks = 20_000)
    public void aThousandMachinesWorkAtOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos corner = remoteChunk(helper, 9400).getBlockAt(0, 200, 0);
        Set<ChunkPos> chunks = new LinkedHashSet<>();
        for (int x = 0; x < 2 * SENSORS; x += 16) {
            for (int z = 0; z < CIRCLES / CIRCLES_PER_ROW * SIZE; z += 16) {
                chunks.add(new ChunkPos(corner.offset(x, 0, z)));
            }
        }
        Stopwatch stopwatch = new Stopwatch(level);

        chunks.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, true));
        helper.startSequence()
            .thenWaitUntil(() -> chunks.forEach(chunk -> assertTicking(helper, chunk.getWorldPosition())))
            .thenExecute(() -> build(level, corner))
            .thenExecute(() -> helper.assertValueEqual(tanks.size() + pumps.size() + others.size() - CIRCLES, 1_000, "devices"))
            .thenIdle(WARM_UP_TICKS)
            .thenExecute(stopwatch::start)
            .thenIdle(MEASURED_TICKS)
            .thenExecute(() -> {
                stopwatch.stop(pumps.size() + " pumps, " + tanks.size() + " tanks and " + SENSORS + " sensors");
                for (BlockPos pump : pumps) {
                    ObservedPart part = (ObservedPart) LevelSignals.of(level).part(pump);
                    helper.assertValueEqual(part.status(), Status.ON, "pump at " + pump);
                }
                long water = tanks.stream().mapToLong(tank -> tank(level, tank).storage().getAmount()).sum();
                helper.assertValueEqual(water, tanks.size() * WATER, "water");
            })
            .thenExecute(() -> chunks.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false)))
            .thenWaitUntil(() -> pumps.forEach(pump -> assertLoaded(helper, pump, false)))
            .thenIdle(20)
            .thenSucceed();
    }

    private void build(ServerLevel level, BlockPos corner) {
        for (int i = 0; i < CIRCLES; i++) {
            BlockPos circle = corner.offset(i % CIRCLES_PER_ROW * SIZE, 0, i / CIRCLES_PER_ROW * SIZE);
            BlockPos tank = circle;
            for (Direction direction : List.of(Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH)) {
                level.setBlockAndUpdate(tank, ModBlocks.FLUID_TANK.defaultBlockState());
                fill(tank(level, tank));
                tanks.add(tank);
                BlockPos pump = tank.relative(direction);
                level.setBlockAndUpdate(pump, ModBlocks.WATER_PUMP.defaultBlockState().setValue(WaterPumpBlock.FACING, direction));
                pumps.add(pump);
                tank = tank.relative(direction, 2);
            }
            BlockPos cable = circle.offset(1, 0, 1);
            level.setBlockAndUpdate(cable, ModBlocks.SIGNAL_CABLE.defaultBlockState());
            level.setBlockAndUpdate(cable.above(), device(ModBlocks.SIGNAL_TEST_BLOCK, 15, DyeColor.WHITE));
            others.add(cable);
            others.add(cable.above());
        }
        for (int i = 0; i < SENSORS; i++) {
            BlockPos sensor = corner.offset(2 * i, SIZE, 0);
            level.setBlockAndUpdate(sensor, device(switch (i % 3) {
                case 0 -> ModBlocks.LIGHT_SENSOR;
                case 1 -> ModBlocks.SOIL_MOISTURE_SENSOR;
                default -> ModBlocks.TEMPERATURE_SENSOR;
            }, 0, DyeColor.WHITE));
            others.add(sensor);
        }
    }

    private static void fill(FluidTankBlockEntity tank) {
        try (Transaction transaction = Transaction.openOuter()) {
            tank.storage().insert(FluidVariant.of(Fluids.WATER), WATER, transaction);
            transaction.commit();
        }
    }

    private static FluidTankBlockEntity tank(ServerLevel level, BlockPos pos) {
        return (FluidTankBlockEntity) level.getBlockEntity(pos);
    }
}
