package dev.signalindustries.gametest;

import static dev.signalindustries.gametest.TestWorld.UNLOAD_DISTANCE;
import static dev.signalindustries.gametest.TestWorld.assertLoaded;
import static dev.signalindustries.gametest.TestWorld.assertTicking;
import static dev.signalindustries.gametest.TestWorld.device;
import static dev.signalindustries.gametest.TestWorld.forceChunks;
import static dev.signalindustries.gametest.TestWorld.remoteChunk;
import static dev.signalindustries.gametest.TestWorld.waitForNextRequest;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.block.ControllerBlockEntity;
import dev.signalindustries.block.FluidTankBlockEntity;
import dev.signalindustries.block.LevelDeviceBlock;
import dev.signalindustries.block.SignalDeviceBlock;
import dev.signalindustries.block.TerminalBlock;
import dev.signalindustries.block.TerminalBlockEntity;
import dev.signalindustries.block.WaterPumpBlock;
import dev.signalindustries.core.scada.Alarm;
import dev.signalindustries.core.scada.AlarmHistory;
import dev.signalindustries.core.scada.AlarmLimits;
import dev.signalindustries.core.scada.Reading;
import dev.signalindustries.core.scada.Status;
import dev.signalindustries.core.scada.Trend;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.core.signal.LossReaction;
import dev.signalindustries.core.signal.ReceivedSignal;
import dev.signalindustries.menu.TerminalMenu;
import dev.signalindustries.menu.TerminalMenu.Reply;
import dev.signalindustries.network.ConfigureDevicePayload;
import dev.signalindustries.network.ForgetDevicePayload;
import dev.signalindustries.network.ManualSignalPayload;
import dev.signalindustries.network.ModNetworking;
import dev.signalindustries.network.TerminalUpdatePayload;
import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.signal.DeviceChange;
import dev.signalindustries.signal.DeviceSettings;
import dev.signalindustries.signal.LevelSignals;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;

/** Runs terminals in a real dedicated-server world, and sends requests that no honest client would send. */
public final class TerminalGameTest implements FabricGameTest {
    /** A cable runs from the tank through the controller to the pump, and another one to the terminal. */
    private static final BlockPos TANK = new BlockPos(1, 2, 1);
    private static final BlockPos TANK_CABLE = TANK.east();
    private static final BlockPos CONTROLLER = TANK.east(2);
    private static final BlockPos PUMP_CABLE = TANK.east(3);
    private static final BlockPos PUMP = TANK.east(4);
    private static final BlockPos TERMINAL = CONTROLLER.south(3);
    /** The pump moves water from here to TARGET. Neither of them has a cable. */
    private static final BlockPos SUPPLY = PUMP.south();
    private static final BlockPos TARGET = PUMP.north();

    /** From a change in the plant to the list: the wait between searches, the search, and the next sample. */
    private static final int UPDATE_TICKS = 65;
    private static final int SAMPLE_TICKS = TerminalBlockEntity.SAMPLE_TICKS + 5;
    /** From a removed device to its alarm. */
    private static final int ALARM_TICKS = UPDATE_TICKS + 5 * TerminalBlockEntity.SAMPLE_TICKS;
    /** From a cut cable to the terminal. */
    private static final int LOSS_TICKS = ReceivedSignal.TIMEOUT + SAMPLE_TICKS;

    private static final String FULL_POWER = "output pump = blue\npump = on";
    private static final AlarmLimits BELOW_1000 = new AlarmLimits(1000, 65_535);

    @GameTest(template = EMPTY_STRUCTURE)
    public void findsTheWholePlantThroughOtherDevices(GameTestHelper helper) {
        placePlant(helper, FULL_POWER);
        helper.startSequence()
            .thenWaitUntil(() -> assertDevices(helper, CONTROLLER, TANK, PUMP))
            .thenExecute(() -> {
                assertReading(helper, CONTROLLER, Reading.automatic(Reading.NO_SIGNAL, Status.RUNNING, Alarm.NONE));
                assertReading(helper, TANK, Reading.automatic(0, Status.NORMAL, Alarm.NONE));
                helper.assertValueEqual(terminal(helper).reading(at(helper, SUPPLY)), Reading.MISSING, "reading of the supply");
                helper.assertFalse(terminal(helper).isIncomplete(), "the list is incomplete");
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void theListFollowsThePlant(GameTestHelper helper) {
        placePlant(helper, "");
        helper.startSequence()
            .thenWaitUntil(() -> assertDevices(helper, CONTROLLER, TANK, PUMP))
            .thenExecute(() -> helper.setBlock(TANK_CABLE, Blocks.AIR))
            .thenIdle(UPDATE_TICKS)
            .thenExecute(() -> assertDevices(helper, CONTROLLER, PUMP))
            .thenExecute(() -> helper.setBlock(TANK_CABLE, device(ModBlocks.LIGHT_SENSOR, 0, DyeColor.WHITE)))
            .thenIdle(UPDATE_TICKS)
            .thenExecute(() -> assertDevices(helper, CONTROLLER, TANK_CABLE, TANK, PUMP))
            // The back of the pump has no port.
            .thenExecute(() -> helper.setBlock(PUMP_CABLE, ModBlocks.WATER_PUMP.defaultBlockState()
                .setValue(WaterPumpBlock.FACING, Direction.EAST)))
            .thenIdle(UPDATE_TICKS)
            .thenExecute(() -> assertDevices(helper, CONTROLLER, TANK_CABLE, TANK))
            .thenSucceed();
    }

    /** Terminals search again when this number has changed. Within one tick, because other tests build too. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void onlyChangesOfThePlantCount(GameTestHelper helper) {
        placePlant(helper, "");
        assertCounts(helper, true, TANK_CABLE, Blocks.AIR.defaultBlockState());
        assertCounts(helper, true, TANK_CABLE, ModBlocks.SIGNAL_CABLE.defaultBlockState());
        assertCounts(helper, true, TANK, device(ModBlocks.FLUID_TANK, 0, DyeColor.RED));
        assertCounts(helper, false, TANK, device(ModBlocks.FLUID_TANK, 7, DyeColor.RED));
        assertCounts(helper, false, TERMINAL, ModBlocks.SCADA_TERMINAL.defaultBlockState().setValue(TerminalBlock.ALARM, true));
        helper.succeed();
    }

    private static void assertCounts(GameTestHelper helper, boolean expected, BlockPos pos, BlockState state) {
        LevelSignals signals = LevelSignals.of(helper.getLevel());
        int before = signals.changes();
        helper.setBlock(pos, state);
        helper.assertValueEqual(signals.changes() != before, expected, "change by " + state);
    }

    /** Each of them can have 1,000 devices, so they must not all read them in the same tick. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void terminalsBuiltTogetherTakeTurns(GameTestHelper helper) {
        List<BlockPos> terminals = IntStream.range(0, 6).mapToObj(TANK::east).toList();
        terminals.forEach(pos -> helper.setBlock(pos, ModBlocks.SCADA_TERMINAL));
        int[] samples = new int[terminals.size()];
        long[] lastSample = new long[terminals.size()];
        helper.startSequence()
            .thenIdle(SAMPLE_TICKS)
            .thenExecuteFor(4 * TerminalBlockEntity.SAMPLE_TICKS, () -> {
                int now = 0;
                for (int i = 0; i < samples.length; i++) {
                    int number = ((TerminalBlockEntity) helper.getBlockEntity(terminals.get(i))).sampleNumber();
                    if (samples[i] != 0 && samples[i] != number) {
                        now++;
                        if (lastSample[i] != 0) {
                            helper.assertValueEqual(helper.getTick() - lastSample[i], (long) TerminalBlockEntity.SAMPLE_TICKS, "ticks between two samples");
                        }
                        lastSample[i] = helper.getTick();
                    }
                    samples[i] = number;
                }
                helper.assertTrue(now <= 1, now + " terminals have read their devices in the same tick");
            })
            .thenExecute(() -> helper.assertTrue(LongStream.of(lastSample).allMatch(tick -> tick != 0), "a terminal has stopped"))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 300)
    public void statusShowsWhatMachinesDo(GameTestHelper helper) {
        placePlant(helper, FULL_POWER);
        fill(helper, SUPPLY, 5);
        helper.startSequence()
            .thenWaitUntil(() -> assertDevices(helper, CONTROLLER, TANK, PUMP))
            .thenIdle(SAMPLE_TICKS + 15)
            .thenExecute(() -> assertStatus(helper, PUMP, 65_535, Status.ON))
            // Nothing is left after five seconds.
            .thenIdle(110)
            .thenExecute(() -> assertStatus(helper, PUMP, 65_535, Status.BLOCKED))
            .thenExecute(() -> controller(helper).setSource("output pump = blue"))
            .thenIdle(SAMPLE_TICKS + 15)
            .thenExecute(() -> assertStatus(helper, PUMP, 0, Status.OFF))
            .thenExecute(() -> controller(helper).setSource(""))
            .thenIdle(SAMPLE_TICKS)
            .thenExecute(() -> assertStatus(helper, CONTROLLER, Reading.NO_SIGNAL, Status.NO_PROGRAM))
            .thenSucceed();
    }

    /** The program runs all the time and wants the pump to run at full speed. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 300)
    public void aManualSignalReplacesWhatAProgramSends(GameTestHelper helper) {
        placePlant(helper, FULL_POWER);
        fill(helper, SUPPLY, 16);
        long[] amount = new long[1];
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertBlockProperty(PUMP, WaterPumpBlock.RUNNING, true))
            .thenExecute(() -> setManual(helper, PUMP, 0))
            .thenIdle(5)
            .thenExecute(() -> amount[0] = amount(helper, TARGET))
            .thenIdle(20)
            .thenExecute(() -> {
                helper.assertBlockProperty(PUMP, WaterPumpBlock.RUNNING, false);
                helper.assertValueEqual(amount(helper, TARGET), amount[0], "water in the target");
                helper.assertValueEqual(signal(helper, PUMP_CABLE, DyeColor.BLUE), 65_535, "signal of the program");
                assertReading(helper, PUMP, new Reading(0, Status.OFF, Alarm.NONE, true, 65_535));
            })
            .thenExecute(() -> setManual(helper, PUMP, 32_768))
            .thenIdle(20)
            .thenExecute(() -> helper.assertTrue(amount(helper, TARGET) > amount[0], "the pump does not run"))
            .thenExecute(() -> setManual(helper, PUMP, null))
            .thenIdle(20)
            .thenExecute(() -> assertReading(helper, PUMP, Reading.automatic(65_535, Status.ON, Alarm.NONE)))
            .thenSucceed();
    }

    /** The tank itself keeps showing its real level. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 300)
    public void aManualSignalReplacesWhatASensorSends(GameTestHelper helper) {
        placePlant(helper, "input level = white\noutput pump = blue\npump = level");
        helper.setBlock(TANK.above(), device(ModBlocks.REDSTONE_OUTPUT, 0, DyeColor.WHITE));
        fill(helper, TANK, 16);
        helper.startSequence()
            .thenIdle(20)
            .thenExecute(() -> setManual(helper, TANK, 30_000))
            .thenIdle(5)
            .thenExecute(() -> {
                helper.assertValueEqual(signal(helper, TANK_CABLE, DyeColor.WHITE), 30_000, "signal of the tank");
                helper.assertValueEqual(signal(helper, PUMP_CABLE, DyeColor.BLUE), 30_000, "signal of the program");
                helper.assertBlockProperty(TANK, LevelDeviceBlock.POWER, 15);
                helper.assertBlockProperty(TANK.above(), LevelDeviceBlock.POWER, 7);
            })
            // Another measurement does not change it.
            .thenExecute(() -> fill(helper, TANK, -8))
            .thenExecute(() -> setManual(helper, TANK.above(), 65_535))
            .thenIdle(5)
            .thenExecute(() -> {
                helper.assertValueEqual(signal(helper, TANK_CABLE, DyeColor.WHITE), 30_000, "signal of the tank");
                helper.assertBlockProperty(TANK, LevelDeviceBlock.POWER, 8);
                helper.assertBlockProperty(TANK.above(), LevelDeviceBlock.POWER, 15);
            })
            .thenExecute(() -> setManual(helper, TANK, null))
            .thenExecute(() -> setManual(helper, TANK.above(), null))
            .thenIdle(5)
            .thenExecute(() -> {
                helper.assertValueEqual(signal(helper, TANK_CABLE, DyeColor.WHITE), 32_767, "signal of the tank");
                helper.assertBlockProperty(TANK.above(), LevelDeviceBlock.POWER, 8);
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 200)
    public void settingsBelongToTheDevice(GameTestHelper helper) {
        placePlant(helper, "");
        DeviceSettings settings = new DeviceSettings("Main tank", BELOW_1000, LossReaction.OFF, new AnalogSignal(5));
        LevelSignals signals = LevelSignals.of(helper.getLevel());
        signals.configure(at(helper, TANK), settings);
        helper.startSequence()
            .thenExecute(() -> helper.setBlock(TERMINAL, Blocks.AIR))
            // Another channel needs new connections, but it is still the same tank.
            .thenExecute(() -> helper.setBlock(TANK, helper.getBlockState(TANK).setValue(SignalDeviceBlock.CHANNEL, DyeColor.RED)))
            .thenIdle(5)
            .thenExecute(() -> {
                helper.assertValueEqual(signals.settings(at(helper, TANK)), settings, "settings");
                helper.assertValueEqual(signal(helper, TANK_CABLE, DyeColor.RED), 5, "signal of the tank");
            })
            .thenExecute(() -> helper.setBlock(TANK, Blocks.AIR))
            .thenExecute(() -> helper.setBlock(TANK, ModBlocks.FLUID_TANK))
            .thenIdle(5)
            .thenExecute(() -> {
                helper.assertValueEqual(signals.settings(at(helper, TANK)), DeviceSettings.DEFAULT, "settings of the new tank");
                helper.assertValueEqual(signal(helper, TANK_CABLE, DyeColor.WHITE), 0, "signal of the new tank");
            })
            .thenSucceed();
    }

    /** The settings belong to a position, and nothing else may get them. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void aPistonCountsAsBreaking(GameTestHelper helper) {
        BlockPos piston = new BlockPos(1, 2, 1);
        helper.setBlock(piston, Blocks.PISTON.defaultBlockState().setValue(DirectionalBlock.FACING, Direction.EAST));
        helper.setBlock(piston.east(), ModBlocks.LIGHT_SENSOR);
        limit(helper, piston.east(), BELOW_1000);
        helper.setBlock(piston.north(), Blocks.REDSTONE_BLOCK);
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertBlockPresent(ModBlocks.LIGHT_SENSOR, piston.east(2)))
            .thenExecute(() -> {
                for (BlockPos pos : List.of(piston.east(), piston.east(2))) {
                    helper.assertValueEqual(LevelSignals.of(helper.getLevel()).settings(at(helper, pos)), DeviceSettings.DEFAULT, "settings");
                }
            })
            .thenSucceed();
    }

    /** Another program can remove a block from the saved world. The game itself never does this without telling the block. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = TestWorld.LOADING_TIMEOUT)
    public void settingsWithoutADeviceAreForgotten(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        LevelSignals signals = LevelSignals.of(level);
        ChunkPos chunk = remoteChunk(helper, 9500);
        BlockPos kept = chunk.getBlockAt(8, 200, 8);
        BlockPos lost = kept.above(2);
        DeviceSettings settings = new DeviceSettings("Sensor", BELOW_1000, LossReaction.OFF, new AnalogSignal(5));
        level.setChunkForced(chunk.x, chunk.z, true);
        for (BlockPos sensor : List.of(kept, lost)) {
            level.setBlockAndUpdate(sensor, ModBlocks.LIGHT_SENSOR.defaultBlockState());
            signals.configure(sensor.asLong(), settings);
        }
        LevelChunk loaded = level.getChunkAt(lost);
        loaded.getSection(loaded.getSectionIndex(lost.getY())).setBlockState(8, lost.getY() & 15, 8, Blocks.AIR.defaultBlockState());
        loaded.setUnsaved(true);
        level.setChunkForced(chunk.x, chunk.z, false);
        helper.startSequence()
            .thenWaitUntil(() -> assertLoaded(helper, kept, false))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, true))
            .thenWaitUntil(() -> assertLoaded(helper, kept, true))
            .thenExecute(() -> {
                assertLoaded(helper, lost, false);
                helper.assertValueEqual(signals.settings(kept.asLong()), settings, "settings of the sensor");
                helper.assertValueEqual(signals.settings(lost.asLong()), DeviceSettings.DEFAULT, "settings of the lost sensor");
                level.setChunkForced(chunk.x, chunk.z, false);
            })
            .thenSucceed();
    }

    /** Nobody has the screen open. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 500)
    public void alarmsStartAndEndByThemselves(GameTestHelper helper) {
        placePlant(helper, FULL_POWER);
        LevelSignals.of(helper.getLevel()).configure(at(helper, TANK), new DeviceSettings("Main tank", BELOW_1000, LossReaction.OFF, null));
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertBlockProperty(TERMINAL, TerminalBlock.ALARM, true))
            .thenExecute(() -> {
                assertAlarms(helper, "Main tank LOW active");
                helper.assertValueEqual(terminal(helper).alarms().getFirst().type(), "signal_industries:fluid_tank", "type");
                helper.assertValueEqual(terminal(helper).reading(at(helper, TANK)).alarm(), Alarm.LOW, "alarm of the tank");
            })
            .thenExecute(() -> fill(helper, TANK, 1))
            .thenIdle(SAMPLE_TICKS)
            .thenExecute(() -> {
                assertAlarms(helper, "Main tank LOW ended");
                helper.assertBlockProperty(TERMINAL, TerminalBlock.ALARM, false);
            })
            // A program that stops needs no limits. The pump loses its signal later.
            .thenExecute(() -> controller(helper).setSource("output b = blue\nb = 1 / b"))
            .thenIdle(SAMPLE_TICKS)
            .thenExecute(() -> assertAlarms(helper, "Main tank LOW ended", " STOPPED active"))
            .thenIdle(LOSS_TICKS)
            .thenExecute(() -> assertAlarms(helper, "Main tank LOW ended", " STOPPED active", " NO_SIGNAL active"))
            .thenExecute(() -> controller(helper).setSource(FULL_POWER))
            .thenIdle(SAMPLE_TICKS)
            .thenExecute(() -> assertAlarms(helper, "Main tank LOW ended", " STOPPED ended", " NO_SIGNAL ended"))
            .thenSucceed();
    }

    /** The margin is only for signals that move. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void newLimitsCountImmediately(GameTestHelper helper) {
        placePlant(helper, FULL_POWER);
        setManual(helper, TANK, 1500);
        limit(helper, TANK, new AlarmLimits(2000, 65_535));
        helper.startSequence()
            .thenWaitUntil(() -> assertAlarms(helper, " LOW active"))
            .thenExecute(() -> limit(helper, TANK, new AlarmLimits(1400, 65_535)))
            .thenIdle(SAMPLE_TICKS)
            .thenExecute(() -> assertAlarms(helper, " LOW ended"))
            .thenExecute(() -> setManual(helper, TANK, 1300))
            .thenIdle(SAMPLE_TICKS)
            .thenExecute(() -> setManual(helper, TANK, 1500))
            .thenIdle(SAMPLE_TICKS)
            .thenExecute(() -> assertAlarms(helper, " LOW ended", " LOW active"))
            .thenSucceed();
    }

    /** Nobody misses it, because it has no name and is not on the dashboard. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void theAlarmOfARemovedDeviceEnds(GameTestHelper helper) {
        placePlant(helper, FULL_POWER);
        limit(helper, TANK, BELOW_1000);
        helper.startSequence()
            .thenWaitUntil(() -> assertAlarms(helper, " LOW active"))
            .thenExecute(() -> helper.setBlock(TANK, Blocks.AIR))
            .thenIdle(ALARM_TICKS)
            .thenExecute(() -> assertAlarms(helper, " LOW ended"))
            .thenExecute(() -> helper.assertValueEqual(terminal(helper).missingDevices(), List.of(), "missing devices"))
            .thenSucceed();
    }

    /** A device can also be missed because its cable is cut. The terminal must not forget its name then. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 1200)
    public void aMissingDeviceIsReportedUntilItReturnsOrIsForgotten(GameTestHelper helper) {
        placePlant(helper, FULL_POWER);
        LevelSignals signals = LevelSignals.of(helper.getLevel());
        long tank = at(helper, TANK);
        signals.configure(tank, new DeviceSettings("Old name", AlarmLimits.NONE, LossReaction.OFF, null));
        helper.startSequence()
            .thenWaitUntil(() -> assertDevices(helper, CONTROLLER, TANK, PUMP))
            .thenWaitUntil(() -> helper.assertValueEqual(terminal(helper).lastName(tank), "Old name", "known name"))
            .thenExecute(() -> signals.configure(tank, new DeviceSettings("Main tank", AlarmLimits.NONE, LossReaction.OFF, null)))
            .thenIdle(SAMPLE_TICKS)
            .thenExecute(() -> helper.setBlock(TANK_CABLE, Blocks.AIR))
            // Players replace cables, so this takes a moment.
            .thenIdle(5 * TerminalBlockEntity.SAMPLE_TICKS - 5)
            .thenExecute(() -> assertAlarms(helper))
            .thenIdle(ALARM_TICKS)
            .thenExecute(() -> {
                assertAlarms(helper, "Main tank NOT_CONNECTED active");
                assertReading(helper, TANK, Reading.automatic(Reading.NO_SIGNAL, Status.MISSING, Alarm.NOT_CONNECTED));
            })
            .thenExecute(() -> helper.setBlock(TANK_CABLE, ModBlocks.SIGNAL_CABLE))
            .thenIdle(UPDATE_TICKS)
            .thenExecute(() -> {
                assertAlarms(helper, "Main tank NOT_CONNECTED ended");
                assertReading(helper, TANK, Reading.automatic(0, Status.NORMAL, Alarm.NONE));
            })
            // Now the tank itself is gone, and with it its settings.
            .thenExecute(() -> helper.setBlock(TANK, Blocks.AIR))
            .thenWaitUntil(() -> assertDevices(helper, CONTROLLER, PUMP))
            // It gets the full time again.
            .thenIdle(3 * TerminalBlockEntity.SAMPLE_TICKS)
            .thenExecute(() -> assertAlarms(helper, "Main tank NOT_CONNECTED ended"))
            .thenIdle(ALARM_TICKS)
            .thenExecute(() -> {
                assertAlarms(helper, "Main tank NOT_CONNECTED ended", "Main tank NOT_CONNECTED active");
                TerminalBlockEntity loaded = load(helper, terminal(helper).saveWithFullMetadata(helper.getLevel().registryAccess()));
                for (TerminalBlockEntity terminal : List.of(terminal(helper), loaded)) {
                    helper.assertValueEqual(terminal.missingDevices().contains(tank), true, "the tank is missing");
                    helper.assertValueEqual(terminal.lastName(tank), "Main tank", "last name");
                    helper.assertValueEqual(terminal.lastType(tank).getBlock(), ModBlocks.FLUID_TANK, "last type");
                }
                TerminalMenu menu = new TerminalMenu(3, terminal(helper), null);
                TerminalUpdatePayload.Plant plant = menu.nextUpdate().orElseThrow().plant().orElseThrow();
                helper.assertValueEqual(plant.devices().size(), 3, "devices in the list");
                helper.assertValueEqual(plant.connected(), 2, "connected devices");
                helper.assertValueEqual(plant.devices().getLast().name(), "Main tank", "name in the list");

                menu.forget(at(helper, PUMP));
                helper.assertValueEqual(menu.reply(), Reply.CONNECTED, "reply for the pump");
                menu.forget(tank);
                helper.assertValueEqual(menu.reply(), Reply.ACCEPTED, "reply for the tank");
                assertAlarms(helper, "Main tank NOT_CONNECTED ended", "Main tank NOT_CONNECTED ended");
                menu.forget(tank);
                helper.assertValueEqual(menu.reply(), Reply.NOT_CONNECTED, "second reply for the tank");
                helper.assertValueEqual(terminal(helper).missingDevices(), List.of(), "missing devices");
            })
            .thenIdle(ALARM_TICKS)
            .thenExecute(() -> assertAlarms(helper, "Main tank NOT_CONNECTED ended", "Main tank NOT_CONNECTED ended"))
            .thenSucceed();
    }

    /** The whole chain: a cut cable stops the program, and that stops the pump. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 800)
    public void aCutCableStopsThePlantUntilItIsRepaired(GameTestHelper helper) {
        placePlant(helper, """
            input  level = white
            output pump  = blue
            pid    flow  = level to 40000 gain 1 integral 20 s
            pump = flow""");
        fill(helper, SUPPLY, 16);
        // Close to the target, because the integral stands still while the pump is at its limit.
        fill(helper, TANK, 9);
        double[] integral = new double[1];
        helper.startSequence()
            .thenWaitUntil(() -> assertDevices(helper, CONTROLLER, TANK, PUMP))
            .thenIdle(SAMPLE_TICKS)
            .thenExecute(() -> {
                assertAlarms(helper);
                helper.assertBlockProperty(PUMP, WaterPumpBlock.RUNNING, true);
            })
            .thenExecute(() -> helper.setBlock(TANK_CABLE, Blocks.AIR))
            // First the program loses the tank, and then the pump loses the program.
            .thenIdle(2 * LOSS_TICKS)
            .thenExecute(() -> {
                assertAlarms(helper, " NO_SIGNAL active", " NO_SIGNAL active");
                assertReading(helper, CONTROLLER, Reading.automatic(Reading.NO_SIGNAL, Status.WAITING, Alarm.NO_SIGNAL));
                assertReading(helper, PUMP, Reading.automatic(0, Status.NO_SIGNAL, Alarm.NO_SIGNAL));
                helper.assertBlockProperty(PUMP, WaterPumpBlock.RUNNING, false);
                integral[0] = controller(helper).run().state().pids().get("flow").integral();
                helper.assertTrue(integral[0] > 0, "the PID controller has not worked");
            })
            .thenIdle(60)
            .thenExecute(() -> {
                helper.assertValueEqual(controller(helper).run().state().pids().get("flow").integral(), integral[0], "integral");
                helper.setBlock(TANK_CABLE, ModBlocks.SIGNAL_CABLE);
            })
            .thenIdle(SAMPLE_TICKS)
            .thenExecute(() -> {
                assertAlarms(helper, " NO_SIGNAL ended", " NO_SIGNAL ended");
                helper.assertBlockProperty(PUMP, WaterPumpBlock.RUNNING, true);
                helper.assertTrue(controller(helper).run().state().pids().get("flow").integral() > integral[0],
                    "the program does not go on where it was");
            })
            .thenSucceed();
    }

    /** The graph shows a gap from then on. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 300)
    public void aRemovedDeviceStaysOnTheDashboard(GameTestHelper helper) {
        placePlant(helper, FULL_POWER);
        helper.startSequence()
            .thenWaitUntil(() -> assertDevices(helper, CONTROLLER, TANK, PUMP))
            .thenExecute(() -> {
                terminal(helper).setOnDashboard(at(helper, TANK), true);
                terminal(helper).setOnDashboard(at(helper, PUMP), true);
            })
            .thenIdle(SAMPLE_TICKS)
            .thenExecute(() -> {
                helper.setBlock(TANK, Blocks.AIR);
                // Nobody misses this one, although the terminal does not see it again after the first line.
                terminal(helper).setOnDashboard(at(helper, PUMP), false);
                helper.setBlock(PUMP, Blocks.AIR);
            })
            .thenIdle(UPDATE_TICKS)
            .thenExecute(() -> {
                helper.assertValueEqual(terminal(helper).dashboard(), List.of(at(helper, TANK)), "dashboard");
                helper.assertValueEqual(terminal(helper).missingDevices(), List.of(at(helper, TANK)), "missing devices");
                int[] trend = terminal(helper).trends().getFirst();
                helper.assertValueEqual(trend[0], 0, "first sample");
                helper.assertValueEqual(trend[trend.length - 1], Trend.GAP, "last sample");
            })
            .thenSucceed();
    }

    /**
     * While only the chunk of the terminal is forced to stay, the one of the tank is unloaded. The one of the
     * controller is in between: Minecraft keeps it in memory, but a question about one of its blocks would load it.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = TestWorld.LOADING_TIMEOUT)
    public void aPlantCanBePartlyUnloaded(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        LevelSignals signals = LevelSignals.of(level);
        ChunkPos near = remoteChunk(helper, 9000);
        ChunkPos middle = new ChunkPos(near.x + UNLOAD_DISTANCE - 3, near.z);
        ChunkPos far = new ChunkPos(near.x + UNLOAD_DISTANCE, near.z);
        BlockPos start = near.getBlockAt(8, 200, 8);
        BlockPos controller = middle.getBlockAt(8, 200, 8);
        BlockPos tank = far.getBlockAt(8, 200, 8);
        long device = tank.asLong();
        DeviceSettings settings = new DeviceSettings("Far tank", BELOW_1000, LossReaction.OFF, new AnalogSignal(700));

        forceChunks(level, near, far, true);
        level.setBlockAndUpdate(start, ModBlocks.SCADA_TERMINAL.defaultBlockState());
        for (BlockPos pos : BlockPos.betweenClosed(start.east(), tank.west())) {
            level.setBlockAndUpdate(pos, ModBlocks.SIGNAL_CABLE.defaultBlockState());
        }
        level.setBlockAndUpdate(controller.above(), ModBlocks.PROGRAMMABLE_CONTROLLER.defaultBlockState());
        ((ControllerBlockEntity) level.getBlockEntity(controller.above())).setSource(FULL_POWER);
        level.setBlockAndUpdate(tank, ModBlocks.FLUID_TANK.defaultBlockState());
        TerminalBlockEntity terminal = (TerminalBlockEntity) level.getBlockEntity(start);
        signals.configure(device, settings);
        helper.startSequence()
            .thenWaitUntil(() -> assertTicking(helper, start))
            .thenWaitUntil(() -> assertRemoteReading(helper, terminal, device, 700, Alarm.LOW))
            .thenExecute(() -> terminal.setOnDashboard(device, true))
            .thenExecute(() -> {
                forceChunks(level, near, far, false);
                level.setChunkForced(near.x, near.z, true);
            })
            .thenWaitUntil(() -> assertLoaded(helper, tank, false))
            .thenWaitUntil(() -> helper.assertValueEqual(terminal.devices(), List.of(controller.above().asLong()), "devices"))
            // Neither the search nor the menu loads a chunk.
            .thenExecuteFor(UPDATE_TICKS, () -> {
                List<TerminalUpdatePayload.Device> devices =
                    new TerminalMenu(1, terminal, null).nextUpdate().orElseThrow().plant().orElseThrow().devices();
                helper.assertValueEqual(devices.stream().map(known -> known.type().getBlock()).toList(),
                    List.of(ModBlocks.PROGRAMMABLE_CONTROLLER, ModBlocks.FLUID_TANK), "blocks in the list");
                helper.assertValueEqual(terminal.reading(controller.above().asLong()).status(), Status.RUNNING, "status");
                helper.assertValueEqual(terminal.reading(device),
                    Reading.automatic(Reading.NO_SIGNAL, Status.NOT_LOADED, Alarm.LOW), "reading");
                assertLoaded(helper, controller, true);
                helper.assertTrue(level.getChunkSource().getChunkNow(middle.x, middle.z) == null, "the middle chunk was loaded");
                assertLoaded(helper, tank, false);
            })
            .thenExecute(() -> {
                assertOneActiveAlarm(helper, terminal);
                helper.assertValueEqual(signals.settings(device), settings, "settings");
            })
            // Also behind a cut cable, nobody knows how a device is that is not loaded.
            .thenExecute(() -> level.setBlockAndUpdate(start.east(), Blocks.AIR.defaultBlockState()))
            .thenWaitUntil(() -> helper.assertValueEqual(terminal.devices(), List.of(), "devices"))
            .thenExecuteFor(ALARM_TICKS, () -> {
                assertOneActiveAlarm(helper, terminal);
                helper.assertValueEqual(terminal.reading(device).status(), Status.NOT_LOADED, "status behind the cut cable");
            })
            .thenExecute(() -> level.setBlockAndUpdate(start.east(), ModBlocks.SIGNAL_CABLE.defaultBlockState()))
            .thenExecute(() -> forceChunks(level, near, far, true))
            .thenWaitUntil(() -> assertLoaded(helper, tank, true))
            // The manual signal does not need the terminal.
            .thenIdle(3)
            .thenExecute(() -> helper.assertValueEqual(signals.part(tank).node(Direction.WEST).signal(0).value(), 700, "signal"))
            .thenWaitUntil(() -> assertRemoteReading(helper, terminal, device, 700, Alarm.LOW))
            .thenExecute(() -> assertOneActiveAlarm(helper, terminal))

            // Now the terminal is unloaded too. Its history and dashboard come back from the saved chunk.
            .thenExecute(() -> forceChunks(level, near, far, false))
            .thenWaitUntil(() -> assertLoaded(helper, start, false))
            .thenWaitUntil(() -> assertLoaded(helper, tank, false))
            // Both ends come first. A tank is not cut off while the way to it is not loaded.
            .thenExecute(() -> {
                level.setChunkForced(near.x, near.z, true);
                level.setChunkForced(far.x, far.z, true);
            })
            .thenWaitUntil(() -> assertTicking(helper, start))
            .thenWaitUntil(() -> assertLoaded(helper, tank, true))
            .thenExecuteFor(ALARM_TICKS, () -> assertOneActiveAlarm(helper, (TerminalBlockEntity) level.getBlockEntity(start)))
            .thenExecute(() -> forceChunks(level, near, far, true))
            .thenWaitUntil(() -> assertRemoteReading(helper, (TerminalBlockEntity) level.getBlockEntity(start), device, 700, Alarm.LOW))
            .thenExecute(() -> {
                TerminalBlockEntity loaded = (TerminalBlockEntity) level.getBlockEntity(start);
                helper.assertTrue(loaded != terminal, "the terminal was not loaded again");
                helper.assertValueEqual(loaded.dashboard(), List.of(device), "dashboard");
                helper.assertValueEqual(loaded.alarms(), terminal.alarms(), "alarms");
                assertOneActiveAlarm(helper, loaded);
            })
            .thenExecute(() -> forceChunks(level, near, far, false))
            .thenSucceed();
    }

    /**
     * Devices also connect to each other, so a solid block of them is a plant. Its far corner has a name.
     *
     * <p>In a batch of its own: so many new devices are too much work for one tick of the engine, and that
     * delays the signals of every other test. Alone, the ticks are much shorter, so many of them pass until the
     * chunk is loaded.
     */
    @GameTest(template = EMPTY_STRUCTURE, batch = "largePlant", timeoutTicks = 20_000)
    public void aDeviceBehindTheEndOfTheListIsNotMissing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = remoteChunk(helper, 11_000);
        BlockPos start = chunk.getBlockAt(0, 200, 0);
        BlockPos corner = chunk.getBlockAt(15, 203, 15);
        BlockState source = device(ModBlocks.SIGNAL_TEST_BLOCK, 3, DyeColor.WHITE);
        level.setChunkForced(chunk.x, chunk.z, true);
        level.setBlockAndUpdate(start.below(), ModBlocks.SCADA_TERMINAL.defaultBlockState());
        List<BlockPos> bottom = BlockPos.betweenClosedStream(start, corner.atY(200)).map(BlockPos::immutable).toList();
        List<BlockPos> others = BlockPos.betweenClosedStream(start.above(), corner).map(BlockPos::immutable).toList();
        bottom.forEach(pos -> level.setBlockAndUpdate(pos, source));
        BlockPos.betweenClosed(corner.atY(201), corner).forEach(pos -> level.setBlockAndUpdate(pos, source));
        LevelSignals.of(level).configure(corner.asLong(), new DeviceSettings("Corner", AlarmLimits.NONE, LossReaction.OFF, null));
        TerminalBlockEntity terminal = (TerminalBlockEntity) level.getBlockEntity(start.below());
        helper.startSequence()
            .thenWaitUntil(() -> assertTicking(helper, start))
            .thenWaitUntil(() -> helper.assertValueEqual(terminal.lastName(corner.asLong()), "Corner", "known name"))
            .thenExecute(() -> others.forEach(pos -> level.setBlockAndUpdate(pos, source)))
            .thenWaitUntil(() -> helper.assertTrue(terminal.isIncomplete(), "the list still has room"))
            .thenExecute(() -> helper.assertValueEqual(terminal.missingDevices(), List.of(corner.asLong()), "missing devices"))
            .thenExecuteFor(ALARM_TICKS, () -> helper.assertValueEqual(terminal.alarms(), List.of(), "alarms"))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, false))
            // Removing the devices is a lot of work as well. The tests of the next batch must not wait for it.
            .thenWaitUntil(() -> assertLoaded(helper, start, false))
            .thenIdle(20)
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void anyDataCanBeLoaded(GameTestHelper helper) {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        helper.setBlock(TERMINAL, ModBlocks.SCADA_TERMINAL);
        terminal(helper).setOnDashboard(5, true);
        terminal(helper).setOnDashboard(-7, true);
        CompoundTag saved = terminal(helper).saveWithFullMetadata(registries);
        helper.assertValueEqual(saved.getString("id"), "signal_industries:scada_terminal", "saved id");
        helper.assertValueEqual(saved.getInt("version"), 2, "saved version");
        helper.assertValueEqual(load(helper, saved).dashboard(), List.of(5L, -7L), "loaded dashboard");

        saved.putLongArray("dashboard", IntStream.range(0, 100).mapToLong(i -> i).toArray());
        ListTag alarms = new ListTag();
        for (int kind : new int[] {-1, 0, 1, 3, Alarm.values().length, 100}) {
            CompoundTag alarm = new CompoundTag();
            alarm.putByte("alarm", (byte) kind);
            alarm.putLong("end", AlarmHistory.Entry.ACTIVE);
            alarm.putInt("signal", 1_000_000);
            alarm.putString("name", "x".repeat(5000));
            alarm.putString("type", "x".repeat(5000));
            alarms.add(alarm);
        }
        saved.put("alarms", alarms);
        // The first one is only a position. The block of the second one belongs to a mod that is not there any more.
        ListTag devices = new ListTag();
        for (int i = 0; i < TerminalBlockEntity.MAX_DEVICES + 5; i++) {
            CompoundTag device = new CompoundTag();
            device.putLong("pos", 1000 + i);
            if (i == 1) {
                CompoundTag type = new CompoundTag();
                type.putString("Name", "unknown:block");
                device.put("type", type);
                device.putString("name", "x".repeat(5000));
            }
            devices.add(device);
        }
        saved.put("devices", devices);
        TerminalBlockEntity loaded = load(helper, saved);
        helper.assertValueEqual(loaded.dashboard().size(), TerminalBlockEntity.MAX_DASHBOARD_SIZE, "size of the dashboard");
        helper.assertValueEqual(loaded.alarms().stream().map(AlarmHistory.Entry::alarm).toList(),
            List.of(Alarm.LOW, Alarm.STOPPED), "loaded alarms");
        helper.assertValueEqual(loaded.missingDevices().size(),
            TerminalBlockEntity.MAX_DASHBOARD_SIZE + TerminalBlockEntity.MAX_DEVICES, "missing devices");
        helper.assertValueEqual(loaded.lastType(1001).getBlock(), Blocks.AIR, "unknown block");
        helper.assertValueEqual(loaded.lastName(1001).length(), DeviceSettings.MAX_NAME_LENGTH, "length of the name");
        // Clients refuse a packet with texts that are too long.
        loaded.setLevel(helper.getLevel());
        transfer(helper, new TerminalMenu(1, loaded, null).nextUpdate().orElseThrow());

        saved.remove("dashboard");
        saved.putString("alarms", "?");
        // Version 1 did not have this list.
        saved.remove("devices");
        helper.assertValueEqual(load(helper, saved).alarms(), List.of(), "alarms");
        helper.assertValueEqual(load(helper, saved).missingDevices(), List.of(), "missing devices");
        helper.succeed();
    }

    /** The client has to know the same as the server after every update, although it gets only the changes. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void updatesContainWhatHasChanged(GameTestHelper helper) {
        placePlant(helper, FULL_POWER);
        fill(helper, SUPPLY, 16);
        ServerPlayer player = playerAt(helper, TERMINAL.above());
        TerminalMenu server = new TerminalMenu(3, terminal(helper), null);
        TerminalMenu client = new TerminalMenu(3, player.getInventory());
        player.server.getPlayerList().remove(player);

        TerminalUpdatePayload first = send(helper, server, client);
        helper.assertTrue(first.plant().orElseThrow().searching(), "the terminal has already searched");
        helper.assertTrue(server.nextUpdate().isEmpty(), "an update without any change");
        helper.startSequence()
            .thenWaitUntil(() -> assertDevices(helper, CONTROLLER, TANK, PUMP))
            .thenExecute(() -> {
                TerminalUpdatePayload update = send(helper, server, client);
                helper.assertValueEqual(update.plant().orElseThrow().devices().size(), 3, "devices");
                helper.assertTrue(update.alarms().isEmpty() && update.trends().isEmpty(), "too much in the update");
            })
            // The tank and the controller stay as they are.
            .thenExecute(() -> setManual(helper, PUMP, 1234))
            .thenIdle(SAMPLE_TICKS)
            .thenExecute(() -> {
                TerminalUpdatePayload update = send(helper, server, client);
                helper.assertTrue(update.plant().isEmpty(), "the list was sent again");
                helper.assertValueEqual(update.samples().orElseThrow().changes().size(), 1, "changes");
                helper.assertValueEqual(client.reading(at(helper, PUMP)).signal(), 1234, "signal of the pump");
            })
            // Without a change, only the graphs go on.
            .thenIdle(TerminalBlockEntity.SAMPLE_TICKS)
            .thenExecute(() -> helper.assertValueEqual(send(helper, server, client).samples().orElseThrow().changes(),
                List.of(), "changes"))
            .thenExecute(() -> {
                terminal(helper).setOnDashboard(at(helper, TANK), true);
                terminal(helper).setOnDashboard(at(helper, PUMP), true);
                limit(helper, TANK, new AlarmLimits(1, 65_535));
            })
            // The new graphs already contain the sample that comes with them.
            .thenIdle(SAMPLE_TICKS)
            .thenExecute(() -> {
                TerminalUpdatePayload update = send(helper, server, client);
                helper.assertTrue(update.trends().isPresent() && update.samples().isPresent(), "too little in the update");
            })
            .thenExecuteFor(60, () -> {
                server.nextUpdate().ifPresent(update -> client.receive(transfer(helper, update)));
                assertSame(helper, server, client);
            })
            .thenExecute(() -> {
                helper.assertValueEqual(client.alarms().active(), 1, "active alarms");
                helper.assertTrue(client.trends().getLast().samples().length >= 5, "the graph does not grow");
            })
            // Nothing else changes after this update, because it is still the same tick.
            .thenExecute(() -> {
                server.nextUpdate().ifPresent(update -> client.receive(transfer(helper, update)));
                LevelSignals.of(helper.getLevel()).configure(at(helper, TANK), new DeviceSettings("Tank", new AlarmLimits(1, 65_535), LossReaction.FULL, null));
                // The other two stay as they are, and nobody needs to hear about them.
                TerminalUpdatePayload update = send(helper, server, client);
                helper.assertTrue(update.samples().isEmpty(), "too much in the update");
                assertChangedDevices(helper, update, 1);
                List<TerminalUpdatePayload.Device> devices = client.plant().devices();
                helper.assertValueEqual(devices.stream().map(TerminalUpdatePayload.Device::name).toList(), List.of("", "Tank", ""), "names");
                helper.assertValueEqual(devices.stream().map(TerminalUpdatePayload.Device::lossReaction).toList(),
                    List.of(LossReaction.OFF, LossReaction.FULL, LossReaction.OFF), "reactions");
            })
            .thenExecute(() -> helper.setBlock(PUMP, Blocks.AIR))
            .thenExecute(() -> fill(helper, TANK, 2))
            .thenExecuteFor(ALARM_TICKS, () -> {
                server.nextUpdate().ifPresent(update -> client.receive(transfer(helper, update)));
                assertSame(helper, server, client);
            })
            .thenExecute(() -> {
                helper.assertValueEqual(client.plant().dashboard().size(), 2, "size of the dashboard");
                helper.assertValueEqual(client.reading(at(helper, PUMP)),
                    Reading.automatic(Reading.NO_SIGNAL, Status.MISSING, Alarm.NOT_CONNECTED), "reading of the removed pump");
                helper.assertFalse(client.isConnected(at(helper, PUMP)), "the client believes that the pump is connected");
                helper.assertTrue(client.isConnected(at(helper, TANK)), "the client believes that the tank is missing");
                helper.assertValueEqual(client.alarms().active(), 1, "active alarms");
            })
            .thenExecute(() -> {
                server.nextUpdate().ifPresent(update -> client.receive(transfer(helper, update)));
                server.forget(at(helper, PUMP));
                TerminalUpdatePayload.Plant plant = send(helper, server, client).plant().orElseThrow();
                helper.assertValueEqual(plant.devices().size(), 2, "devices without the pump");
                helper.assertValueEqual(plant.dashboard().size(), 1, "size of the dashboard without the pump");
                helper.assertValueEqual(client.alarms().active(), 0, "active alarms without the pump");
            })
            .thenSucceed();
    }

    /** Whoever builds next to a large plant would otherwise send the whole list to everyone who watches it. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void theListIsNotSentAgainForTheSameDevices(GameTestHelper helper) {
        placePlant(helper, FULL_POWER);
        ServerPlayer player = playerAt(helper, TERMINAL.above());
        TerminalMenu server = new TerminalMenu(3, terminal(helper), null);
        TerminalMenu client = new TerminalMenu(3, player.getInventory());
        player.server.getPlayerList().remove(player);
        int[] revision = new int[1];

        helper.startSequence()
            .thenWaitUntil(() -> assertDevices(helper, CONTROLLER, TANK, PUMP))
            .thenExecute(() -> {
                name(helper, PUMP, "Pump");
                send(helper, server, client);
                revision[0] = terminal(helper).listRevision();
                helper.setBlock(TANK_CABLE.above(), ModBlocks.SIGNAL_CABLE);
            })
            .thenWaitUntil(() -> helper.assertTrue(terminal(helper).listRevision() != revision[0], "the terminal has not searched again"))
            // The new cable and the new name are in the same update.
            .thenExecute(() -> {
                name(helper, TANK, "Tank");
                assertChangedDevices(helper, send(helper, server, client), 1);
                helper.assertTrue(server.nextUpdate().isEmpty(), "the change was sent twice");
            })
            .thenExecute(() -> helper.setBlock(PUMP, Blocks.AIR))
            .thenWaitUntil(() -> helper.assertFalse(terminal(helper).isConnected(at(helper, PUMP)), "the pump is still connected"))
            // The terminal still knows the name of the pump, but its settings are gone. That is not a change each time.
            .thenExecute(() -> {
                helper.assertTrue(send(helper, server, client).plant().isPresent(), "the client does not know that the pump is missing");
                name(helper, TANK, "Main tank");
                assertChangedDevices(helper, send(helper, server, client), 1);
                helper.assertValueEqual(client.plant().devices().stream().map(TerminalUpdatePayload.Device::name).toList(),
                    List.of("", "Main tank", "Pump"), "names");
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void requestsOfPlayersAreChecked(GameTestHelper helper) {
        placePlant(helper, FULL_POWER);
        ServerPlayer player = playerAt(helper, TERMINAL.above());
        helper.useBlock(TERMINAL, player);
        helper.assertTrue(player.containerMenu instanceof TerminalMenu, "the menu did not open");
        TerminalMenu menu = (TerminalMenu) player.containerMenu;
        int id = menu.containerId;
        long tank = at(helper, TANK);
        long pump = at(helper, PUMP);
        DeviceSettings expected = new DeviceSettings("Main tank", new AlarmLimits(5, 70), LossReaction.KEEP, null);
        ConfigureDevicePayload valid = new ConfigureDevicePayload(id, tank, change("  Main tank ", 5, 70, LossReaction.KEEP, true));

        helper.startSequence()
            .thenWaitUntil(() -> assertDevices(helper, CONTROLLER, TANK, PUMP))
            .thenExecute(() -> {
                ModNetworking.receive(new ConfigureDevicePayload(id + 1, tank, change("x", 1, 2, LossReaction.FULL, true)), player);
                ModNetworking.receive(new ManualSignalPayload(id + 1, tank, 7), player);
                ModNetworking.receive(new ForgetDevicePayload(id + 1, tank), player);
                assertSettings(helper, menu, TANK, DeviceSettings.DEFAULT, Reply.NONE);
                ModNetworking.receive(valid, player);
                assertSettings(helper, menu, TANK, expected, Reply.ACCEPTED);
                helper.assertValueEqual(terminal(helper).dashboard(), List.of(tank), "dashboard");
                ModNetworking.receive(new ManualSignalPayload(id, tank, 7), player);
                assertSettings(helper, menu, TANK, expected.withManualSignal(new AnalogSignal(7)), Reply.ACCEPTED);
                // Other settings do not switch off the manual signal.
                ModNetworking.receive(valid, player);
                assertSettings(helper, menu, TANK, expected.withManualSignal(new AnalogSignal(7)), Reply.ACCEPTED);
                // All kinds of requests share the limit.
                ModNetworking.receive(new ManualSignalPayload(id, tank, 8), player);
                assertSettings(helper, menu, TANK, expected.withManualSignal(new AnalogSignal(7)), Reply.TOO_FAST);
                ModNetworking.receive(new ConfigureDevicePayload(id, tank, change("x", 1, 2, LossReaction.FULL, true)), player);
                assertSettings(helper, menu, TANK, expected.withManualSignal(new AnalogSignal(7)), Reply.TOO_FAST);
                // Another player does not have to wait for that.
                ServerPlayer other = playerAt(helper, TERMINAL.above());
                helper.useBlock(TERMINAL, other);
                TerminalMenu otherMenu = (TerminalMenu) other.containerMenu;
                ModNetworking.receive(new ConfigureDevicePayload(otherMenu.containerId, tank, valid.change()), other);
                assertSettings(helper, otherMenu, TANK, expected.withManualSignal(new AnalogSignal(7)), Reply.ACCEPTED);
                other.server.getPlayerList().remove(other);
                waitForNextRequest();
                ModNetworking.receive(new ManualSignalPayload(id, tank, ManualSignalPayload.AUTOMATIC), player);
                assertSettings(helper, menu, TANK, expected, Reply.ACCEPTED);
                waitForNextRequest();
                ModNetworking.receive(new ForgetDevicePayload(id, tank), player);
                assertSettings(helper, menu, TANK, expected, Reply.CONNECTED);
            })
            .thenExecute(() -> {
                // The checks of the numbers and devices, without the limit for the frequency.
                for (int[] limits : new int[][] {{-1, 5}, {5, 65_536}, {5, 5}, {6, 5}, {Integer.MIN_VALUE, Integer.MAX_VALUE}}) {
                    menu.configure(tank, change("x", limits[0], limits[1], LossReaction.OFF, false));
                    assertSettings(helper, menu, TANK, expected, Reply.INVALID);
                }
                for (int signal : new int[] {-2, 65_536, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
                    menu.setManualSignal(tank, signal);
                    assertSettings(helper, menu, TANK, expected, Reply.INVALID);
                }
                // These devices exist, or could exist, but this terminal has no connection to them.
                for (BlockPos other : List.of(SUPPLY, TANK_CABLE, TERMINAL, TANK.above(5))) {
                    menu.configure(at(helper, other), change("x", 1, 2, LossReaction.OFF, true));
                    assertSettings(helper, menu, other, DeviceSettings.DEFAULT, Reply.NOT_CONNECTED);
                    menu.setManualSignal(at(helper, other), 5);
                    assertSettings(helper, menu, other, DeviceSettings.DEFAULT, Reply.NOT_CONNECTED);
                }
                // A controller has no signal that could be replaced.
                menu.setManualSignal(at(helper, CONTROLLER), 5);
                assertSettings(helper, menu, CONTROLLER, DeviceSettings.DEFAULT, Reply.NOT_CONNECTED);
                menu.forget(at(helper, TANK.above(5)));
                assertSettings(helper, menu, TANK, expected, Reply.NOT_CONNECTED);
                helper.assertValueEqual(terminal(helper).dashboard(), List.of(tank), "dashboard");
            })
            .thenExecute(() -> {
                // Within one tick, because the server closes the menu in the next one.
                int replies = menu.replyNumber();
                player.getAbilities().mayBuild = false;
                ModNetworking.receive(new ManualSignalPayload(id, pump, 0), player);
                player.getAbilities().mayBuild = true;
                Vec3 position = player.position();
                player.setPos(position.add(0, 20, 0));
                ModNetworking.receive(new ManualSignalPayload(id, pump, 0), player);
                player.setPos(position);
                helper.assertValueEqual(menu.replyNumber(), replies, "number of replies");
                assertSettings(helper, menu, PUMP, DeviceSettings.DEFAULT, Reply.NOT_CONNECTED);
            })
            .thenExecute(() -> {
                player.closeContainer();
                ModNetworking.receive(new ManualSignalPayload(id, pump, 0), player);
                assertSettings(helper, menu, PUMP, DeviceSettings.DEFAULT, Reply.NOT_CONNECTED);
                player.server.getPlayerList().remove(player);
            })
            .thenSucceed();
    }

    /** Two players have the same terminal open, and each one changes something else, in every order. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 300)
    public void changesOfTwoPlayersDoNotUndoEachOther(GameTestHelper helper) {
        placePlant(helper, FULL_POWER);
        TerminalMenu alice = new TerminalMenu(1, terminal(helper), null);
        TerminalMenu bob = new TerminalMenu(2, terminal(helper), null);
        LevelSignals signals = LevelSignals.of(helper.getLevel());
        long pump = at(helper, PUMP);
        DeviceSettings start = new DeviceSettings("Old", new AlarmLimits(10, 20), LossReaction.OFF, new AnalogSignal(3));
        DeviceSettings end = new DeviceSettings("New", new AlarmLimits(15, 30), LossReaction.KEEP, new AnalogSignal(3));
        List<DeviceChange> changes = List.of(change("New", null, null, null, null), change(null, 15, null, null, null),
            change(null, null, 30, null, null), change(null, null, null, LossReaction.KEEP, null), change(null, null, null, null, true));
        helper.startSequence()
            .thenWaitUntil(() -> assertDevices(helper, CONTROLLER, TANK, PUMP))
            .thenExecute(() -> {
                for (int a = 0; a < changes.size(); a++) {
                    for (int b = 0; b < changes.size(); b++) {
                        signals.configure(pump, start);
                        terminal(helper).setOnDashboard(pump, false);
                        alice.configure(pump, changes.get(a));
                        bob.configure(pump, changes.get(b));
                        List<Integer> done = List.of(a, b);
                        String who = "after the changes " + done + ": ";
                        DeviceSettings now = signals.settings(pump);
                        helper.assertValueEqual(bob.reply(), Reply.ACCEPTED, who + "reply");
                        helper.assertValueEqual(now.name(), done.contains(0) ? end.name() : start.name(), who + "name");
                        helper.assertValueEqual(now.limits().low(), done.contains(1) ? 15 : 10, who + "lower limit");
                        helper.assertValueEqual(now.limits().high(), done.contains(2) ? 30 : 20, who + "upper limit");
                        helper.assertValueEqual(now.lossReaction(), done.contains(3) ? end.lossReaction() : start.lossReaction(), who + "reaction");
                        helper.assertValueEqual(now.manualSignal(), start.manualSignal(), who + "manual signal");
                        helper.assertValueEqual(terminal(helper).dashboard().contains(pump), done.contains(4), who + "dashboard");
                    }
                }
                // The last one counts if both change the same.
                alice.configure(pump, change("Alice", null, null, null, null));
                bob.configure(pump, change("Bob", null, null, null, null));
                helper.assertValueEqual(signals.settings(pump).name(), "Bob", "name");
                // Each of these limits is possible with the old one, but not both together.
                signals.configure(pump, start);
                alice.configure(pump, change(null, 19, null, null, null));
                bob.configure(pump, change("Never", null, 15, null, true));
                assertSettings(helper, bob, PUMP, new DeviceSettings("Old", new AlarmLimits(19, 20), LossReaction.OFF, new AnalogSignal(3)),
                    Reply.INVALID);
                bob.configure(pump, DeviceChange.NOTHING);
                assertSettings(helper, bob, PUMP, new DeviceSettings("Old", new AlarmLimits(19, 20), LossReaction.OFF, new AnalogSignal(3)),
                    Reply.ACCEPTED);
            })
            .thenSucceed();
    }

    /**
     * A terminal can stand outside of a protected area and be connected with devices inside. There is no spawn protection
     * on the test server, but Minecraft answers the same question for places behind the world border.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 300)
    public void playersCannotControlWhatIsProtectedFromThem(GameTestHelper helper) {
        placePlant(helper, FULL_POWER);
        ServerPlayer player = playerAt(helper, TERMINAL.above());
        TerminalMenu menu = new TerminalMenu(1, terminal(helper), player);
        TerminalMenu watcher = new TerminalMenu(2, terminal(helper), null);
        long pump = at(helper, PUMP);
        helper.startSequence()
            .thenWaitUntil(() -> assertDevices(helper, CONTROLLER, TANK, PUMP))
            .thenExecute(() -> {
                WorldBorder border = helper.getLevel().getWorldBorder();
                WorldBorder.Settings before = border.createSettings();
                BlockPos terminal = helper.absolutePos(TERMINAL);
                // Other tests run at the same time, so the border has to be back before the end of the tick.
                border.setCenter(terminal.getX() + 0.5, terminal.getZ() + 0.5);
                border.setSize(3);
                try {
                    helper.assertFalse(helper.getLevel().mayInteract(player, helper.absolutePos(PUMP)), "the pump is not protected");
                    for (DeviceChange change : List.of(change("x", null, null, null, null), change(null, 1, null, null, null),
                            change(null, null, 1, null, null), change(null, null, null, LossReaction.FULL, null),
                            change("x", 1, 2, LossReaction.FULL, true))) {
                        menu.configure(pump, change);
                        assertSettings(helper, menu, PUMP, DeviceSettings.DEFAULT, Reply.PROTECTED);
                    }
                    for (int signal : new int[] {0, 65_535, ManualSignalPayload.AUTOMATIC}) {
                        menu.setManualSignal(pump, signal);
                        assertSettings(helper, menu, PUMP, DeviceSettings.DEFAULT, Reply.PROTECTED);
                    }
                    helper.assertValueEqual(terminal(helper).dashboard(), List.of(), "dashboard");
                    // The dashboard belongs to the terminal, which the player may use.
                    menu.configure(pump, change(null, null, null, null, true));
                    assertSettings(helper, menu, PUMP, DeviceSettings.DEFAULT, Reply.ACCEPTED);
                    helper.assertValueEqual(terminal(helper).dashboard(), List.of(pump), "dashboard");
                    helper.assertTrue(watcher.nextUpdate().isPresent(), "the protected device cannot be seen");
                } finally {
                    border.applySettings(before);
                }
                menu.configure(pump, change("x", null, null, null, null));
                helper.assertValueEqual(menu.reply(), Reply.ACCEPTED, "reply without the protection");
                player.server.getPlayerList().remove(player);
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 300)
    public void theDashboardHasALimitedSize(GameTestHelper helper) {
        helper.setBlock(TERMINAL, ModBlocks.SCADA_TERMINAL);
        List<BlockPos> sensors = IntStream.rangeClosed(1, TerminalBlockEntity.MAX_DASHBOARD_SIZE + 1).mapToObj(TERMINAL::above)
            .filter(pos -> pos.getY() < 8).toList();
        List<BlockPos> devices = Stream.concat(sensors.stream(), Stream.of(TERMINAL.west(), TERMINAL.west(2))).toList();
        devices.forEach(pos -> helper.setBlock(pos, ModBlocks.LIGHT_SENSOR));
        TerminalMenu menu = new TerminalMenu(3, terminal(helper), null);
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertValueEqual(terminal(helper).devices().size(), devices.size(), "devices"))
            .thenExecute(() -> {
                for (int i = 0; i < devices.size(); i++) {
                    menu.configure(at(helper, devices.get(i)), change("Sensor " + i, 0, 65_535, LossReaction.OFF, true));
                    helper.assertValueEqual(menu.reply(), i < TerminalBlockEntity.MAX_DASHBOARD_SIZE ? Reply.ACCEPTED
                        : Reply.DASHBOARD_FULL, "reply for device " + i);
                }
                helper.assertValueEqual(terminal(helper).dashboard(), devices.stream()
                    .limit(TerminalBlockEntity.MAX_DASHBOARD_SIZE).map(pos -> at(helper, pos)).toList(), "dashboard");
                menu.configure(at(helper, devices.getFirst()), change("", 0, 65_535, LossReaction.OFF, false));
                helper.assertValueEqual(terminal(helper).dashboard().size(), TerminalBlockEntity.MAX_DASHBOARD_SIZE - 1, "size");
            })
            // Players can still take a device off the dashboard after it is gone.
            .thenExecute(() -> helper.setBlock(devices.getLast(), Blocks.AIR))
            .thenExecute(() -> terminal(helper).setOnDashboard(at(helper, devices.getLast()), true))
            .thenExecute(() -> {
                menu.configure(at(helper, devices.getLast()), change("", 0, 65_535, LossReaction.OFF, true));
                helper.assertValueEqual(menu.reply(), Reply.NOT_CONNECTED, "reply");
            })
            .thenIdle(UPDATE_TICKS)
            .thenExecute(() -> {
                menu.forget(at(helper, devices.getLast()));
                helper.assertValueEqual(menu.reply(), Reply.ACCEPTED, "reply");
                helper.assertFalse(terminal(helper).dashboard().contains(at(helper, devices.getLast())), "still on the dashboard");
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theMenuBelongsToOneTerminalAndToBuilders(GameTestHelper helper) {
        helper.setBlock(TERMINAL, ModBlocks.SCADA_TERMINAL);
        ServerPlayer player = playerAt(helper, TERMINAL.above());
        player.getAbilities().mayBuild = false;
        helper.useBlock(TERMINAL, player);
        helper.assertTrue(player.containerMenu == player.inventoryMenu, "the menu opened in adventure mode");
        player.getAbilities().mayBuild = true;
        helper.useBlock(TERMINAL, player);
        TerminalMenu menu = (TerminalMenu) player.containerMenu;
        helper.assertTrue(menu.stillValid(player), "the menu closes at once");
        // The lamp changes the block, but it is still the same terminal.
        helper.setBlock(TERMINAL, helper.getBlockState(TERMINAL).setValue(TerminalBlock.ALARM, true));
        helper.assertTrue(menu.stillValid(player), "the lamp closes the menu");
        helper.setBlock(TERMINAL, Blocks.AIR);
        helper.setBlock(TERMINAL, ModBlocks.SCADA_TERMINAL);
        helper.assertFalse(menu.stillValid(player), "the menu of the old terminal is still open");
        player.server.getPlayerList().remove(player);
        helper.succeed();
    }

    /** Thai letters take three bytes each. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void namesAreLimitedWhileReadingARequest(GameTestHelper helper) {
        DeviceChange longest = change("ก".repeat(DeviceSettings.MAX_NAME_LENGTH), 5, 6, LossReaction.KEEP, true);
        RegistryFriendlyByteBuf buffer = buffer(helper);
        for (DeviceChange change : List.of(longest, DeviceChange.NOTHING)) {
            ConfigureDevicePayload request = new ConfigureDevicePayload(3, Long.MIN_VALUE, change);
            ConfigureDevicePayload.CODEC.encode(buffer, request);
            helper.assertValueEqual(ConfigureDevicePayload.CODEC.decode(buffer), request, "request");
        }
        buffer.clear();
        buffer.writeVarInt(3);
        buffer.writeVarLong(5);
        buffer.writeBoolean(true);
        buffer.writeUtf("x".repeat(DeviceSettings.MAX_NAME_LENGTH + 1));
        try {
            ConfigureDevicePayload.CODEC.decode(buffer);
        } catch (DecoderException e) {
            helper.succeed();
            return;
        }
        helper.fail("The request was accepted");
    }

    /** This mod's screen sends only known ones. The others become the safe one. */
    /** Minecraft disconnects a player for whom a packet is too large. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void theLargestUpdateIsSmallEnough(GameTestHelper helper) {
        // Such numbers take the most space.
        long pos = new BlockPos(-30_000_000, -60, -30_000_000).asLong();
        String name = "ก".repeat(DeviceSettings.MAX_NAME_LENGTH);
        BlockState type = ModBlocks.WATER_PUMP.defaultBlockState().setValue(SignalDeviceBlock.CHANNEL, DyeColor.BLACK).setValue(WaterPumpBlock.FACING, Direction.DOWN);
        List<TerminalUpdatePayload.Device> devices = Collections.nCopies(TerminalBlockEntity.MAX_LIST_SIZE,
            new TerminalUpdatePayload.Device(pos, type, name, 65_534, 65_535, LossReaction.KEEP));
        List<TerminalUpdatePayload.Change> changes = IntStream.range(0, devices.size())
            .mapToObj(i -> new TerminalUpdatePayload.Change(i, new Reading(65_535, Status.WAITING, Alarm.NO_SIGNAL, true, 65_535))).toList();
        AlarmHistory.Entry alarm = new AlarmHistory.Entry(pos, "x".repeat(TerminalBlockEntity.MAX_TYPE_LENGTH), name, Alarm.NO_SIGNAL,
            65_535, Long.MAX_VALUE, AlarmHistory.Entry.ACTIVE);
        TerminalUpdatePayload update = new TerminalUpdatePayload(100,
            Optional.of(new TerminalUpdatePayload.Plant(false, true, devices, TerminalBlockEntity.MAX_DEVICES,
                Collections.nCopies(TerminalBlockEntity.MAX_DASHBOARD_SIZE, pos))),
            List.of(),
            Optional.of(Collections.nCopies(TerminalBlockEntity.MAX_DASHBOARD_SIZE, Collections.nCopies(Trend.LENGTH, 65_535))),
            Optional.of(new TerminalUpdatePayload.Alarms(devices.size(), Collections.nCopies(AlarmHistory.MAX_ENTRIES, alarm))),
            Optional.of(new TerminalUpdatePayload.Samples(false, changes)));
        transfer(helper, update);
        RegistryFriendlyByteBuf buffer = buffer(helper);
        TerminalUpdatePayload.CODEC.encode(buffer, update);
        // Minecraft allows 1 MiB.
        helper.assertTrue(buffer.readableBytes() < 512 * 1024, "an update with " + buffer.readableBytes() + " bytes");
        SignalIndustries.LOGGER.info("The largest update of a terminal has {} bytes", buffer.readableBytes());
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void anUnknownReactionInARequestSwitchesOff(GameTestHelper helper) {
        for (int reaction : new int[] {-1, LossReaction.values().length, Integer.MAX_VALUE, Integer.MIN_VALUE}) {
            RegistryFriendlyByteBuf buffer = buffer(helper);
            buffer.writeVarInt(3).writeVarLong(5).writeBoolean(false).writeBoolean(false).writeBoolean(false);
            buffer.writeBoolean(true);
            buffer.writeVarInt(reaction).writeBoolean(false);
            helper.assertValueEqual(ConfigureDevicePayload.CODEC.decode(buffer),
                new ConfigureDevicePayload(3, 5, change(null, null, null, LossReaction.OFF, null)), "request with " + reaction);
        }
        helper.succeed();
    }

    /** Null for everything that stays as it is. */
    private static DeviceChange change(String name, Integer low, Integer high, LossReaction lossReaction, Boolean onDashboard) {
        return new DeviceChange(Optional.ofNullable(name), Optional.ofNullable(low), Optional.ofNullable(high),
            Optional.ofNullable(lossReaction), Optional.ofNullable(onDashboard));
    }

    private static void placePlant(GameTestHelper helper, String program) {
        for (BlockPos tank : List.of(TANK, SUPPLY, TARGET)) {
            helper.setBlock(tank, ModBlocks.FLUID_TANK);
        }
        for (BlockPos cable : List.of(TANK_CABLE, PUMP_CABLE, CONTROLLER.south(), CONTROLLER.south(2))) {
            helper.setBlock(cable, ModBlocks.SIGNAL_CABLE);
        }
        helper.setBlock(CONTROLLER, ModBlocks.PROGRAMMABLE_CONTROLLER);
        controller(helper).setSource(program);
        helper.setBlock(PUMP, ModBlocks.WATER_PUMP.defaultBlockState()
            .setValue(WaterPumpBlock.FACING, Direction.NORTH).setValue(SignalDeviceBlock.CHANNEL, DyeColor.BLUE));
        helper.setBlock(TERMINAL, ModBlocks.SCADA_TERMINAL);
    }

    private static ControllerBlockEntity controller(GameTestHelper helper) {
        return helper.getBlockEntity(CONTROLLER);
    }

    private static TerminalBlockEntity terminal(GameTestHelper helper) {
        return helper.getBlockEntity(TERMINAL);
    }

    private static TerminalBlockEntity load(GameTestHelper helper, CompoundTag saved) {
        return (TerminalBlockEntity) BlockEntity.loadStatic(helper.absolutePos(TERMINAL), helper.getBlockState(TERMINAL),
            saved, helper.getLevel().registryAccess());
    }

    private static long at(GameTestHelper helper, BlockPos pos) {
        return helper.absolutePos(pos).asLong();
    }

    /** Null returns to the automatic signal. */
    private static void setManual(GameTestHelper helper, BlockPos pos, Integer signal) {
        LevelSignals signals = LevelSignals.of(helper.getLevel());
        long device = at(helper, pos);
        signals.configure(device, signals.settings(device).withManualSignal(signal == null ? null : new AnalogSignal(signal)));
    }

    private static void name(GameTestHelper helper, BlockPos pos, String name) {
        LevelSignals.of(helper.getLevel()).configure(at(helper, pos), new DeviceSettings(name, AlarmLimits.NONE, LossReaction.OFF, null));
    }

    private static void limit(GameTestHelper helper, BlockPos pos, AlarmLimits limits) {
        LevelSignals signals = LevelSignals.of(helper.getLevel());
        long device = at(helper, pos);
        signals.configure(device, new DeviceSettings("", limits, LossReaction.OFF, signals.settings(device).manualSignal()));
    }

    private static int signal(GameTestHelper helper, BlockPos cable, DyeColor channel) {
        return LevelSignals.of(helper.getLevel()).part(helper.absolutePos(cable))
            .node(Direction.UP).signal(channel.getId()).value();
    }

    private static long amount(GameTestHelper helper, BlockPos tank) {
        FluidTankBlockEntity blockEntity = helper.getBlockEntity(tank);
        return blockEntity.storage().getAmount();
    }

    /** Adds water, or removes it if the number is negative. */
    private static void fill(GameTestHelper helper, BlockPos tank, int buckets) {
        FluidTankBlockEntity blockEntity = helper.getBlockEntity(tank);
        FluidVariant water = FluidVariant.of(Fluids.WATER);
        long droplets = Math.abs(buckets) * FluidTankBlockEntity.CAPACITY / 16;
        try (Transaction transaction = Transaction.openOuter()) {
            long moved = buckets < 0 ? blockEntity.storage().extract(water, droplets, transaction)
                : blockEntity.storage().insert(water, droplets, transaction);
            helper.assertValueEqual(moved, droplets, "moved water");
            transaction.commit();
        }
    }

    @SuppressWarnings("removal") // There is no other mock player that can open menus.
    private static ServerPlayer playerAt(GameTestHelper helper, BlockPos pos) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setPos(Vec3.atBottomCenterOf(helper.absolutePos(pos)));
        return player;
    }

    private static RegistryFriendlyByteBuf buffer(GameTestHelper helper) {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
    }

    /** What arrives after the way through the network. */
    private static TerminalUpdatePayload transfer(GameTestHelper helper, TerminalUpdatePayload update) {
        RegistryFriendlyByteBuf buffer = buffer(helper);
        TerminalUpdatePayload.CODEC.encode(buffer, update);
        TerminalUpdatePayload received = TerminalUpdatePayload.CODEC.decode(buffer);
        helper.assertValueEqual(received, update, "update");
        helper.assertValueEqual(buffer.readableBytes(), 0, "bytes left");
        return received;
    }

    private static TerminalUpdatePayload send(GameTestHelper helper, TerminalMenu server, TerminalMenu client) {
        TerminalUpdatePayload update = server.nextUpdate().orElseThrow();
        client.receive(transfer(helper, update));
        assertSame(helper, server, client);
        return update;
    }

    private static void assertChangedDevices(GameTestHelper helper, TerminalUpdatePayload update, Integer... expected) {
        helper.assertTrue(update.plant().isEmpty(), "the whole list was sent");
        helper.assertValueEqual(update.changedDevices().stream().map(TerminalUpdatePayload.ChangedDevice::index).toList(),
            List.of(expected), "changed devices");
    }

    private static void assertSame(GameTestHelper helper, TerminalMenu server, TerminalMenu client) {
        TerminalBlockEntity terminal = terminal(helper);
        helper.assertValueEqual(client.plant(), server.plant(), "plant");
        helper.assertValueEqual(client.alarms().entries(), terminal.alarms(), "alarms");
        helper.assertValueEqual(client.readings(),
            client.plant().devices().stream().map(device -> terminal.reading(device.pos())).toList(), "readings");
        helper.assertValueEqual(client.trends().stream().map(trend -> Arrays.toString(trend.samples())).toList(),
            terminal.trends().stream().map(Arrays::toString).toList(), "graphs");
    }

    private static void assertDevices(GameTestHelper helper, BlockPos... expected) {
        helper.assertValueEqual(terminal(helper).devices(),
            Stream.of(expected).map(pos -> at(helper, pos)).toList(), "devices");
    }

    private static void assertReading(GameTestHelper helper, BlockPos pos, Reading expected) {
        helper.assertValueEqual(terminal(helper).reading(at(helper, pos)), expected, "reading of " + pos);
    }

    private static void assertStatus(GameTestHelper helper, BlockPos pos, int signal, Status status) {
        assertReading(helper, pos, Reading.automatic(signal, status, Alarm.NONE));
    }

    /** Each one as its name, the reason, and whether it is active. The oldest one comes first. */
    private static void assertAlarms(GameTestHelper helper, String... expected) {
        helper.assertValueEqual(terminal(helper).alarms().stream()
            .map(entry -> entry.name() + " " + entry.alarm() + (entry.isActive() ? " active" : " ended")).toList(),
            List.of(expected), "alarms");
    }

    private static void assertRemoteReading(GameTestHelper helper, TerminalBlockEntity terminal, long device, int signal, Alarm alarm) {
        helper.assertValueEqual(terminal.reading(device).signal(), signal, "signal");
        helper.assertValueEqual(terminal.reading(device).alarm(), alarm, "alarm");
    }

    private static void assertOneActiveAlarm(GameTestHelper helper, TerminalBlockEntity terminal) {
        helper.assertValueEqual(terminal.alarms().stream().map(AlarmHistory.Entry::isActive).toList(), List.of(true), "active alarms");
    }

    private static void assertSettings(GameTestHelper helper, TerminalMenu menu, BlockPos pos, DeviceSettings expected, Reply reply) {
        helper.assertValueEqual(LevelSignals.of(helper.getLevel()).settings(at(helper, pos)), expected, "settings of " + pos);
        helper.assertValueEqual(menu.reply(), reply, "reply");
    }
}
