package dev.signalindustries.gametest;

import static dev.signalindustries.gametest.TestWorld.assertLoaded;
import static dev.signalindustries.gametest.TestWorld.assertNoSignal;
import static dev.signalindustries.gametest.TestWorld.assertTicking;
import static dev.signalindustries.gametest.TestWorld.device;
import static dev.signalindustries.gametest.TestWorld.remoteChunk;

import dev.signalindustries.block.ControllerBlock;
import dev.signalindustries.block.ControllerBlockEntity;
import dev.signalindustries.block.LevelDeviceBlock;
import dev.signalindustries.block.TerminalBlockEntity;
import dev.signalindustries.block.WaterPumpBlock;
import dev.signalindustries.core.scada.Alarm;
import dev.signalindustries.core.scada.AlarmLimits;
import dev.signalindustries.core.scada.Status;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.core.signal.LossReaction;
import dev.signalindustries.core.signal.ReceivedSignal;
import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.signal.DevicePart;
import dev.signalindustries.signal.DeviceSettings;
import dev.signalindustries.signal.LevelSignals;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Cuts cables, unloads chunks and lets a device fail, and looks at what the machines do. */
public final class LostSignalGameTest implements FabricGameTest {
    private static final int SETTLE_TICKS = 6;
    /** From a cut cable to the machine. */
    private static final int LOSS_TICKS = ReceivedSignal.TIMEOUT + SETTLE_TICKS;
    private static final int LOSS_TICKS_AFTER_LOADING = ReceivedSignal.TIMEOUT_AFTER_LOADING + SETTLE_TICKS;
    private static final int SIGNAL = 9 * 4369;

    /** One row for each reaction: a source, a cable with a pump above it, and a redstone output. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 200)
    public void everyMachineDoesWhatIsSetForIt(GameTestHelper helper) {
        BlockState source = device(ModBlocks.SIGNAL_TEST_BLOCK, 9, DyeColor.WHITE);
        for (LossReaction reaction : LossReaction.values()) {
            BlockPos cable = cable(reaction);
            helper.setBlock(cable.west(), source);
            helper.setBlock(cable, ModBlocks.SIGNAL_CABLE);
            helper.setBlock(cable.east(), ModBlocks.REDSTONE_OUTPUT);
            helper.setBlock(cable.above(), ModBlocks.WATER_PUMP.defaultBlockState().setValue(WaterPumpBlock.FACING, Direction.EAST));
            for (BlockPos machine : List.of(cable.east(), cable.above())) {
                react(helper.getLevel(), helper.absolutePos(machine), reaction);
            }
        }
        helper.startSequence()
            .thenIdle(LOSS_TICKS)
            .thenExecute(() -> assertMachines(helper, false, SIGNAL, SIGNAL, SIGNAL))
            .thenExecute(() -> forEachReaction(reaction -> helper.setBlock(cable(reaction).west(), Blocks.AIR)))
            // They keep the signal for almost a second.
            .thenExecuteFor(ReceivedSignal.TIMEOUT - 2, () -> assertMachines(helper, false, SIGNAL, SIGNAL, SIGNAL))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertMachines(helper, true, 0, SIGNAL, 65_535))
            .thenExecuteFor(40, () -> assertMachines(helper, true, 0, SIGNAL, 65_535))
            // Another choice counts immediately.
            .thenExecute(() -> react(helper.getLevel(), helper.absolutePos(cable(LossReaction.OFF).east()), LossReaction.FULL))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> helper.assertBlockProperty(cable(LossReaction.OFF).east(), LevelDeviceBlock.POWER, 15))
            .thenExecute(() -> forEachReaction(reaction -> helper.setBlock(cable(reaction).west(), source)))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertMachines(helper, false, SIGNAL, SIGNAL, SIGNAL))
            .thenSucceed();
    }

    private static void forEachReaction(Consumer<LossReaction> action) {
        List.of(LossReaction.values()).forEach(action);
    }

    private static BlockPos cable(LossReaction reaction) {
        return new BlockPos(3, 2, 1 + 2 * reaction.ordinal());
    }

    /** @param expected one signal for each reaction */
    private static void assertMachines(GameTestHelper helper, boolean lost, int... expected) {
        for (LossReaction reaction : LossReaction.values()) {
            int signal = expected[reaction.ordinal()];
            BlockPos output = cable(reaction).east();
            BlockPos pump = cable(reaction).above();
            for (BlockPos machine : List.of(output, pump)) {
                DevicePart part = part(helper, helper.absolutePos(machine));
                helper.assertValueEqual(part.signal(), new AnalogSignal(signal), "signal with " + reaction + " at " + machine);
                helper.assertValueEqual(part.hasLostSignal(), lost, "lost signal with " + reaction + " at " + machine);
            }
            helper.assertBlockProperty(output, LevelDeviceBlock.POWER, new AnalogSignal(signal).toRedstone());
            helper.assertBlockProperty(pump, WaterPumpBlock.RUNNING, signal > 0);
        }
    }

    /** The cable is in front of a controller, which would pause, and of an output, which would switch off. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 200)
    public void aCableCanBeReplacedWithoutStoppingAnything(GameTestHelper helper) {
        BlockPos cable = new BlockPos(2, 2, 3);
        BlockPos controller = cable.east();
        BlockPos output = controller.east(2);
        helper.setBlock(cable.west(), device(ModBlocks.SIGNAL_TEST_BLOCK, 9, DyeColor.WHITE));
        helper.setBlock(cable, ModBlocks.SIGNAL_CABLE);
        helper.setBlock(controller, ModBlocks.PROGRAMMABLE_CONTROLLER);
        helper.<ControllerBlockEntity>getBlockEntity(controller).setSource("input a = white\noutput b = blue\nb = a");
        helper.setBlock(controller.east(), ModBlocks.SIGNAL_CABLE);
        helper.setBlock(output, device(ModBlocks.REDSTONE_OUTPUT, 0, DyeColor.BLUE));
        helper.setBlock(cable.above(), ModBlocks.REDSTONE_OUTPUT);
        Runnable steady = () -> {
            helper.assertBlockProperty(output, LevelDeviceBlock.POWER, 9);
            helper.assertBlockProperty(cable.above(), LevelDeviceBlock.POWER, 9);
            helper.assertBlockProperty(controller, ControllerBlock.STATUS, ControllerBlock.Status.RUNNING);
        };
        helper.startSequence()
            .thenIdle(2 * SETTLE_TICKS)
            .thenExecute(steady)
            .thenExecute(() -> helper.destroyBlock(cable))
            .thenExecuteFor(ReceivedSignal.TIMEOUT - 4, steady)
            .thenExecute(() -> assertNoSignal(helper, cable.above(), DyeColor.WHITE))
            .thenExecute(() -> helper.setBlock(cable, ModBlocks.SIGNAL_CABLE))
            .thenExecuteFor(2 * LOSS_TICKS, steady)
            .thenSucceed();
    }

    /** Before the first signal, a machine stays as it is for a while. But a player who takes control does not wait. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void aManualSignalNeedsNoOtherSignalBefore(GameTestHelper helper) {
        BlockPos output = new BlockPos(2, 2, 2);
        helper.setBlock(output, ModBlocks.REDSTONE_OUTPUT);
        LevelSignals.of(helper.getLevel()).configure(helper.absolutePos(output).asLong(),
            DeviceSettings.DEFAULT.withManualSignal(AnalogSignal.FULL));
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> helper.assertBlockProperty(output, LevelDeviceBlock.POWER, 15))
            // It does not need the other signal, so it does not miss it either.
            .thenIdle(LOSS_TICKS)
            .thenExecute(() -> {
                DevicePart part = (DevicePart) LevelSignals.of(helper.getLevel()).part(helper.absolutePos(output));
                helper.assertFalse(part.hasLostSignal(), "the machine has lost its signal");
                helper.assertValueEqual(part.status(), Status.ON, "status");
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void onlyMachinesThatNeedItSaveTheirLastSignal(GameTestHelper helper) {
        BlockPos source = new BlockPos(3, 2, 3);
        helper.setBlock(source, device(ModBlocks.SIGNAL_TEST_BLOCK, 9, DyeColor.WHITE));
        for (LossReaction reaction : LossReaction.values()) {
            BlockPos machine = source.relative(Direction.from2DDataValue(reaction.ordinal()));
            helper.setBlock(machine, ModBlocks.REDSTONE_OUTPUT);
            react(helper.getLevel(), helper.absolutePos(machine), reaction);
        }
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                ServerLifecycleEvents.BEFORE_SAVE.invoker().onBeforeSave(helper.getLevel().getServer(), false, false);
                for (LossReaction reaction : LossReaction.values()) {
                    BlockPos machine = source.relative(Direction.from2DDataValue(reaction.ordinal()));
                    helper.assertTrue(Objects.equals(LevelSignals.of(helper.getLevel()).lastSignal(helper.absolutePos(machine)),
                        reaction == LossReaction.KEEP ? new AnalogSignal(SIGNAL) : null), "wrong last signal with " + reaction);
                }
            })
            .thenSucceed();
    }

    /** The exact last signal is not visible at the block, so it has to come from the saved settings. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = TestWorld.LOADING_TIMEOUT)
    public void machinesWithoutASignalStayAsTheyAreAfterReloading(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = remoteChunk(helper, 10_000);
        BlockPos source = chunk.getBlockAt(8, 200, 8);
        BlockPos keeps = source.east();
        BlockPos full = source.west();
        BlockPos off = source.above();
        BlockPos pump = source.below();
        level.setChunkForced(chunk.x, chunk.z, true);
        level.setBlockAndUpdate(source, ModBlocks.LIGHT_SENSOR.defaultBlockState());
        LevelSignals.of(level).configure(source.asLong(), DeviceSettings.DEFAULT.withManualSignal(new AnalogSignal(40_000)));
        for (BlockPos machine : List.of(keeps, full, off)) {
            level.setBlockAndUpdate(machine, ModBlocks.REDSTONE_OUTPUT.defaultBlockState());
        }
        level.setBlockAndUpdate(pump, ModBlocks.WATER_PUMP.defaultBlockState());
        react(level, keeps, LossReaction.KEEP);
        react(level, full, LossReaction.FULL);
        react(level, pump, LossReaction.FULL);
        Runnable pumpRuns = () -> helper.assertTrue(level.getBlockState(pump).getValue(WaterPumpBlock.RUNNING), "the pump has stopped");
        Runnable withoutSignal = () -> {
            assertRemote(helper, keeps, 12_345, true);
            assertRemote(helper, full, 65_535, true);
            assertRemote(helper, off, 0, true);
            pumpRuns.run();
        };
        helper.startSequence()
            .thenWaitUntil(() -> assertTicking(helper, source))
            // Other tests do what Minecraft does before it saves the world. This signal is newer, so only unloading saves it.
            .thenIdle(20)
            .thenExecute(() -> LevelSignals.of(level).configure(source.asLong(),
                DeviceSettings.DEFAULT.withManualSignal(new AnalogSignal(12_345))))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertRemote(helper, keeps, 12_345, false))
            .thenExecute(() -> level.setBlockAndUpdate(source, Blocks.AIR.defaultBlockState()))
            .thenIdle(LOSS_TICKS)
            .thenExecute(withoutSignal)
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, false))
            .thenWaitUntil(() -> assertLoaded(helper, keeps, false))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, true))
            .thenWaitUntil(() -> assertLoaded(helper, keeps, true))
            // Minecraft saves block ticks with the chunk, so one can run before the machine knows its signal.
            .thenExecute(() -> List.of(keeps, full, off).forEach(machine -> level.scheduleTick(machine, ModBlocks.REDSTONE_OUTPUT, 1)))
            // Until the signal counts as lost again, the machines stay as they were saved.
            .thenExecuteFor(LOSS_TICKS_AFTER_LOADING, () -> {
                assertRemotePower(helper, keeps, 12_345);
                assertRemotePower(helper, full, 65_535);
                assertRemotePower(helper, off, 0);
                pumpRuns.run();
            })
            .thenExecute(withoutSignal)
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, false))
            .thenSucceed();
    }

    /**
     * Minecraft loads two more chunks around a forced one, but the blocks in the outer one do not run. A sensor there
     * cannot measure any more.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = TestWorld.LOADING_TIMEOUT)
    public void aSensorThatDoesNotRunEndsItsSignal(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos near = remoteChunk(helper, 10_500);
        ChunkPos far = new ChunkPos(near.x + 2, near.z);
        BlockPos output = near.getBlockAt(8, 200, 8);
        BlockPos sensor = far.getBlockAt(8, 200, 8);
        level.setChunkForced(near.x, near.z, true);
        level.setChunkForced(far.x, far.z, true);
        level.setBlockAndUpdate(output, ModBlocks.REDSTONE_OUTPUT.defaultBlockState());
        for (BlockPos cable : BlockPos.betweenClosed(output.east(), sensor.west())) {
            level.setBlockAndUpdate(cable, ModBlocks.SIGNAL_CABLE.defaultBlockState());
        }
        level.setBlockAndUpdate(sensor, ModBlocks.TEMPERATURE_SENSOR.defaultBlockState());
        // Every temperature is too high.
        LevelSignals.of(level).configure(sensor.asLong(), new DeviceSettings("", new AlarmLimits(0, 1), LossReaction.OFF, null));
        BlockPos terminalPos = output.east().above();
        level.setBlockAndUpdate(terminalPos, ModBlocks.SCADA_TERMINAL.defaultBlockState());
        TerminalBlockEntity terminal = (TerminalBlockEntity) level.getBlockEntity(terminalPos);
        int[] measured = new int[1];
        helper.startSequence()
            .thenWaitUntil(() -> assertTicking(helper, output))
            .thenWaitUntil(() -> assertTicking(helper, sensor))
            .thenIdle(20)
            .thenExecute(() -> {
                measured[0] = part(helper, sensor).signal().value();
                helper.assertTrue(measured[0] > 0, "there is nothing to lose");
            })
            // Two checks later, the signal is still there, because the sensor measures.
            .thenExecuteFor(100, () -> assertRemote(helper, output, measured[0], false))
            .thenWaitUntil(() -> helper.assertValueEqual(terminal.reading(sensor.asLong()).alarm(), Alarm.HIGH, "alarm"))
            .thenExecute(() -> level.setChunkForced(far.x, far.z, false))
            .thenWaitUntil(() -> assertRemote(helper, output, 0, true))
            .thenExecute(() -> {
                DevicePart part = part(helper, sensor);
                helper.assertFalse(level.getChunkSource().isPositionTicking(ChunkPos.asLong(sensor)), "the sensor still runs");
                helper.assertTrue(part.signal() == null, "the sensor still has a signal");
                helper.assertValueEqual(part.status(), Status.NOT_LOADED, "status of the sensor");
            })
            .thenIdle(2 * TerminalBlockEntity.SAMPLE_TICKS)
            .thenExecute(() -> {
                helper.assertValueEqual(terminal.reading(sensor.asLong()).status(), Status.NOT_LOADED, "status at the terminal");
                helper.assertValueEqual(terminal.reading(sensor.asLong()).alarm(), Alarm.HIGH, "alarm while nobody knows the temperature");
            })
            .thenExecute(() -> level.setChunkForced(far.x, far.z, true))
            .thenWaitUntil(() -> assertRemote(helper, output, measured[0], false))
            .thenExecute(() -> {
                level.setChunkForced(near.x, near.z, false);
                level.setChunkForced(far.x, far.z, false);
            })
            .thenSucceed();
    }

    /** Without this, one mistake in the mod would stop the server, and again after each start. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void aDeviceThatFailsIsSwitchedOffAlone(GameTestHelper helper) {
        BlockPos faulty = new BlockPos(2, 2, 2);
        BlockPos output = faulty.east();
        BlockPos terminalPos = faulty.north();
        BlockPos source = new BlockPos(2, 2, 5);
        helper.setBlock(faulty, FaultyBlock.INSTANCE);
        helper.setBlock(output, ModBlocks.REDSTONE_OUTPUT);
        helper.setBlock(terminalPos, ModBlocks.SCADA_TERMINAL);
        helper.setBlock(source, device(ModBlocks.SIGNAL_TEST_BLOCK, 3, DyeColor.WHITE));
        helper.setBlock(source.east(), ModBlocks.REDSTONE_OUTPUT);
        long device = helper.absolutePos(faulty).asLong();
        TerminalBlockEntity terminal = helper.getBlockEntity(terminalPos);
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertValueEqual(terminal.devices().size(), 2, "devices"))
            // The place of the terminal decides when it looks for them, and that can be before the outputs react.
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                helper.assertBlockProperty(output, LevelDeviceBlock.POWER, 15);
                helper.assertBlockProperty(source.east(), LevelDeviceBlock.POWER, 3);
            })
            .thenExecute(() -> LevelSignals.of(helper.getLevel()).configure(device, DeviceSettings.DEFAULT.withManualSignal(AnalogSignal.ZERO)))
            .thenIdle(LOSS_TICKS + TerminalBlockEntity.SAMPLE_TICKS)
            .thenExecute(() -> {
                helper.assertBlockProperty(output, LevelDeviceBlock.POWER, 0);
                helper.assertValueEqual(terminal.reading(device).status(), Status.FAILED, "status");
                helper.assertValueEqual(terminal.reading(device).alarm(), Alarm.FAILED, "alarm");
                helper.assertValueEqual(terminal.reading(helper.absolutePos(output).asLong()).alarm(), Alarm.NO_SIGNAL, "alarm of the output");
            })
            .thenExecute(() -> helper.setBlock(source, device(ModBlocks.SIGNAL_TEST_BLOCK, 7, DyeColor.WHITE)))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> helper.assertBlockProperty(source.east(), LevelDeviceBlock.POWER, 7))
            // Players can repair it by placing it again.
            .thenExecute(() -> helper.setBlock(faulty, Blocks.AIR))
            .thenExecute(() -> helper.setBlock(faulty, FaultyBlock.INSTANCE))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> helper.assertBlockProperty(output, LevelDeviceBlock.POWER, 15))
            .thenSucceed();
    }

    private static void react(ServerLevel level, BlockPos machine, LossReaction reaction) {
        LevelSignals.of(level).configure(machine.asLong(), new DeviceSettings("", AlarmLimits.NONE, reaction, null));
    }

    /** Takes an absolute position. */
    private static DevicePart part(GameTestHelper helper, BlockPos pos) {
        assertLoaded(helper, pos, true);
        return (DevicePart) LevelSignals.of(helper.getLevel()).part(pos);
    }

    private static void assertRemote(GameTestHelper helper, BlockPos output, int signal, boolean lost) {
        DevicePart part = part(helper, output);
        helper.assertValueEqual(part.signal(), new AnalogSignal(signal), "signal at " + output);
        helper.assertValueEqual(part.hasLostSignal(), lost, "lost signal at " + output);
        assertRemotePower(helper, output, signal);
    }

    private static void assertRemotePower(GameTestHelper helper, BlockPos output, int signal) {
        assertLoaded(helper, output, true);
        helper.assertValueEqual(helper.getLevel().getBlockState(output).getValue(LevelDeviceBlock.POWER),
            new AnalogSignal(signal).toRedstone(), "power at " + output);
    }
}
