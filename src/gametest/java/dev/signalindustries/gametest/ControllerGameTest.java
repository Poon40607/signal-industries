package dev.signalindustries.gametest;

import static dev.signalindustries.gametest.TestWorld.assertLoaded;
import static dev.signalindustries.gametest.TestWorld.assertNoSignal;
import static dev.signalindustries.gametest.TestWorld.assertTicking;
import static dev.signalindustries.gametest.TestWorld.device;
import static dev.signalindustries.gametest.TestWorld.remoteChunk;
import static dev.signalindustries.gametest.TestWorld.takePackets;
import static dev.signalindustries.gametest.TestWorld.waitForNextRequest;

import dev.signalindustries.block.ControllerBlock;
import dev.signalindustries.block.ControllerBlock.Status;
import dev.signalindustries.block.ControllerBlockEntity;
import dev.signalindustries.block.FluidTankBlockEntity;
import dev.signalindustries.block.LevelDeviceBlock;
import dev.signalindustries.block.SignalDeviceBlock;
import dev.signalindustries.block.WaterPumpBlock;
import dev.signalindustries.core.plc.Channels;
import dev.signalindustries.core.plc.Program;
import dev.signalindustries.core.plc.ProgramError;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.core.signal.ReceivedSignal;
import dev.signalindustries.menu.ControllerMenu;
import dev.signalindustries.menu.ControllerMenu.Reply;
import dev.signalindustries.menu.ControllerMenu.Version;
import dev.signalindustries.network.ApplyProgramPayload;
import dev.signalindustries.network.ModNetworking;
import dev.signalindustries.network.ProgramPayload;
import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.registry.ModComponents;
import dev.signalindustries.signal.LevelSignals;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;

/** Runs controllers in a real dedicated-server world, and sends requests that no honest client would send. */
public final class ControllerGameTest implements FabricGameTest {
    private static final BlockPos CONTROLLER = new BlockPos(3, 2, 3);
    private static final BlockPos WEST = CONTROLLER.west();
    private static final BlockPos EAST = CONTROLLER.east();
    /** The pump moves water from SUPPLY to TANK. */
    private static final BlockPos SUPPLY = new BlockPos(2, 2, 3);
    private static final BlockPos PUMP = SUPPLY.east();
    private static final BlockPos TANK = PUMP.east();
    private static final int SETTLE_TICKS = 6;
    /** From a cut cable to the lamp. */
    private static final int LOSS_TICKS = ReceivedSignal.TIMEOUT + SETTLE_TICKS;

    private static final String INVERT = "input a = white\noutput b = blue\nb = 65535 - a";
    private static final String DIVIDE = "input a = white\noutput b = blue\nb = 131070000 / a";
    private static final String WRONG = "input a = white\nb = 1";

    /** The complete chain: the level of a tank, a program, a pump. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 400)
    public void aProgramKeepsATankBetweenTwoLevels(GameTestHelper helper) {
        placeTankControl(helper, FluidTankBlockEntity.CAPACITY, 0, """
            input  level = white
            output pump  = blue
            if level < 10000 then
              pump = on
            elseif level > 20000 then
              pump = off
            end""");
        long capacity = FluidTankBlockEntity.CAPACITY;
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertTrue(amount(helper, TANK) > capacity * 20_000 / 65_535, "still filling"))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                helper.assertBlockProperty(PUMP, WaterPumpBlock.RUNNING, false);
                helper.assertTrue(amount(helper, TANK) < capacity * 23_000 / 65_535, "the pump stopped too late");
            })
            // Between the two levels nothing happens.
            .thenExecute(() -> move(helper, TANK, -capacity / 10))
            .thenExecuteFor(20, () -> helper.assertBlockProperty(PUMP, WaterPumpBlock.RUNNING, false))
            .thenExecute(() -> move(helper, TANK, -capacity / 10))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> helper.assertBlockProperty(PUMP, WaterPumpBlock.RUNNING, true))
            .thenSucceed();
    }

    /** The flow of the pump has to become equal to what is taken, although nothing measures that. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 2600)
    public void aProgramHoldsALevelWhileWaterIsTaken(GameTestHelper helper) {
        long capacity = FluidTankBlockEntity.CAPACITY;
        long target = capacity * 40_000 / 65_535;
        placeTankControl(helper, capacity / 2, capacity / 2, """
            input  level = white
            output pump  = blue
            filter smooth = level over 1 s
            pid    flow   = smooth to 40000 gain 4 integral 20 s
            pump = flow""");
        helper.startSequence()
            .thenExecuteFor(1000, () -> moveBack(helper, 40))
            .thenExecute(() -> assertClose(helper, amount(helper, TANK), target, capacity / 200))
            .thenExecuteFor(100, () -> moveBack(helper, 80))
            .thenExecute(() -> helper.assertTrue(amount(helper, TANK) < target - capacity / 50, "nothing disturbed the level"))
            .thenExecuteFor(1000, () -> moveBack(helper, 80))
            .thenExecute(() -> assertClose(helper, amount(helper, TANK), target, capacity / 200))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theStrongestSideCountsAndTheSidesStaySeparate(GameTestHelper helper) {
        place(helper, CONTROLLER, "input a = white\noutput b = blue\nb = a + 1");
        helper.setBlock(WEST, device(ModBlocks.SIGNAL_TEST_BLOCK, 3, DyeColor.WHITE));
        helper.setBlock(EAST, ModBlocks.SIGNAL_CABLE);
        helper.setBlock(CONTROLLER.above(), device(ModBlocks.SIGNAL_TEST_BLOCK, 9, DyeColor.WHITE));
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                assertSignal(helper, EAST, DyeColor.BLUE, 9 * 4369 + 1);
                assertNoSignal(helper, EAST, DyeColor.WHITE);
                assertSignal(helper, WEST, DyeColor.WHITE, 3 * 4369);
            })
            .thenExecute(() -> helper.destroyBlock(CONTROLLER.above()))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertSignal(helper, EAST, DyeColor.BLUE, 3 * 4369 + 1))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theLampShowsTheState(GameTestHelper helper) {
        helper.setBlock(EAST, ModBlocks.SIGNAL_CABLE);
        helper.setBlock(WEST, ModBlocks.SIGNAL_TEST_BLOCK);
        place(helper, CONTROLLER, "");
        ControllerMenu menu = new ControllerMenu(1, controller(helper), null);
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertStatus(helper, menu, Status.EMPTY))
            .thenExecute(() -> controller(helper).setSource(INVERT))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                assertStatus(helper, menu, Status.RUNNING);
                assertSignal(helper, EAST, DyeColor.BLUE, 65_535);
            })
            .thenExecute(() -> controller(helper).setSource(WRONG))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                assertStatus(helper, menu, Status.STOPPED);
                assertNoSignal(helper, EAST, DyeColor.BLUE);
                helper.assertValueEqual(controller(helper).source(), WRONG, "kept text");
                helper.assertTrue(menu.fault().isEmpty(), "a mistake in the text is not a fault");
            })
            .thenExecute(() -> controller(helper).setSource(""))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertStatus(helper, menu, Status.EMPTY))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aFaultStopsTheProgramUntilItIsAppliedAgain(GameTestHelper helper) {
        helper.setBlock(WEST, device(ModBlocks.SIGNAL_TEST_BLOCK, 1, DyeColor.WHITE));
        helper.setBlock(EAST, ModBlocks.SIGNAL_CABLE);
        place(helper, CONTROLLER, DIVIDE);
        ControllerMenu menu = new ControllerMenu(1, controller(helper), null);
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                assertStatus(helper, menu, Status.RUNNING);
                assertSignal(helper, EAST, DyeColor.BLUE, 30_000);
                helper.assertValueEqual(menu.signal(DyeColor.WHITE.getId()), 4369, "input in the menu");
                helper.assertValueEqual(menu.signal(DyeColor.BLUE.getId()), 30_000, "output in the menu");
                helper.assertValueEqual(menu.signal(DyeColor.RED.getId()), 0, "unused channel in the menu");
            })
            .thenExecute(() -> helper.setBlock(WEST, ModBlocks.SIGNAL_TEST_BLOCK))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                assertStatus(helper, menu, Status.STOPPED);
                assertNoSignal(helper, EAST, DyeColor.BLUE);
                helper.assertFalse(menu.hasSignal(DyeColor.BLUE.getId()), "the menu shows an output");
                helper.assertValueEqual(menu.fault(),
                    Optional.of(new ProgramError(ProgramError.Kind.DIVISION_BY_ZERO, 3, 15, List.of())), "fault");
            })
            .thenExecute(() -> helper.setBlock(WEST, device(ModBlocks.SIGNAL_TEST_BLOCK, 1, DyeColor.WHITE)))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                assertStatus(helper, menu, Status.STOPPED);
                // The division would work now, so only the saved fault keeps the program stopped.
                assertLoadsAs(helper, controller(helper).saveWithFullMetadata(helper.getLevel().registryAccess()), DIVIDE, Status.STOPPED);
            })
            .thenExecute(() -> controller(helper).setSource(DIVIDE))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                assertStatus(helper, menu, Status.RUNNING);
                assertSignal(helper, EAST, DyeColor.BLUE, 30_000);
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 200)
    public void aProgramPausesWithoutItsInput(GameTestHelper helper) {
        helper.setBlock(WEST, device(ModBlocks.SIGNAL_TEST_BLOCK, 2, DyeColor.WHITE));
        helper.setBlock(EAST, ModBlocks.SIGNAL_CABLE);
        place(helper, CONTROLLER, "input a = white\ninput extra = red\noutput b = blue\nvar n = 0\nn = n + 1\n"
            + "if missing extra then b = n else b = 0 end");
        ControllerMenu menu = new ControllerMenu(1, controller(helper), null);
        int[] before = new int[1];
        helper.startSequence()
            // Nobody sends on red, but the program can do without it.
            .thenIdle(LOSS_TICKS)
            .thenExecute(() -> {
                assertStatus(helper, menu, Status.RUNNING);
                helper.assertTrue(signal(helper, EAST, DyeColor.BLUE) > 0, "the program does not see that the input is missing");
                helper.assertTrue(menu.hasSignal(DyeColor.WHITE.getId()), "white has no signal in the menu");
                helper.assertFalse(menu.hasSignal(DyeColor.RED.getId()), "red has a signal in the menu");
            })
            .thenExecute(() -> helper.destroyBlock(WEST))
            .thenIdle(LOSS_TICKS)
            .thenExecute(() -> {
                assertStatus(helper, menu, Status.WAITING);
                assertNoSignal(helper, EAST, DyeColor.BLUE);
                helper.assertFalse(menu.hasSignal(DyeColor.WHITE.getId()), "white has a signal in the menu");
                helper.assertFalse(menu.hasSignal(DyeColor.BLUE.getId()), "blue has a signal in the menu");
                helper.assertValueEqual(menu.signal(DyeColor.WHITE.getId()), 2 * 4369, "last input in the menu");
                before[0] = controller(helper).run().output(0).value();
            })
            .thenIdle(20)
            .thenExecute(() -> helper.setBlock(WEST, device(ModBlocks.SIGNAL_TEST_BLOCK, 2, DyeColor.WHITE)))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                assertStatus(helper, menu, Status.RUNNING);
                int now = signal(helper, EAST, DyeColor.BLUE);
                helper.assertTrue(now > before[0] && now <= before[0] + SETTLE_TICKS,
                    "the program did not stand still: " + before[0] + " became " + now);
            })
            .thenSucceed();
    }

    /** Each one needs a signal of the other one, so none of them may wait until the other one runs. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 300)
    public void controllersThatNeedEachOtherRecover(GameTestHelper helper) {
        BlockPos other = EAST.east();
        helper.setBlock(WEST, device(ModBlocks.SIGNAL_TEST_BLOCK, 2, DyeColor.WHITE));
        helper.setBlock(EAST, ModBlocks.SIGNAL_CABLE);
        place(helper, CONTROLLER, "input a = white\ninput back = red\noutput b = blue\nb = a + back * 0");
        place(helper, other, "input b = blue\noutput back = red\nback = b");
        Runnable bothRun = () -> {
            helper.assertBlockProperty(CONTROLLER, ControllerBlock.STATUS, Status.RUNNING);
            helper.assertBlockProperty(other, ControllerBlock.STATUS, Status.RUNNING);
            assertSignal(helper, EAST, DyeColor.RED, 2 * 4369);
        };
        helper.startSequence()
            .thenIdle(LOSS_TICKS)
            .thenExecute(bothRun)
            .thenExecute(() -> helper.destroyBlock(WEST))
            .thenIdle(2 * LOSS_TICKS)
            .thenExecute(() -> {
                helper.assertBlockProperty(CONTROLLER, ControllerBlock.STATUS, Status.WAITING);
                helper.assertBlockProperty(other, ControllerBlock.STATUS, Status.WAITING);
                assertNoSignal(helper, EAST, DyeColor.BLUE);
                assertNoSignal(helper, EAST, DyeColor.RED);
            })
            .thenIdle(40)
            .thenExecute(() -> helper.setBlock(WEST, device(ModBlocks.SIGNAL_TEST_BLOCK, 2, DyeColor.WHITE)))
            .thenIdle(2 * SETTLE_TICKS)
            .thenExecute(bothRun)
            .thenExecuteFor(2 * LOSS_TICKS, bothRun)
            .thenSucceed();
    }

    /** "a" follows "not b" and "b" follows "a", each one step later. This repeats every four steps. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void twoControllersFormAnOscillator(GameTestHelper helper) {
        place(helper, CONTROLLER, "input b = orange\noutput a = white\na = not b");
        helper.setBlock(EAST, ModBlocks.SIGNAL_CABLE);
        place(helper, EAST.east(), "input a = white\noutput b = orange\nb = a");
        StringBuilder seen = new StringBuilder();
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecuteFor(16, () -> seen.append(signal(helper, EAST, DyeColor.WHITE) > 0 ? '1' : '0'))
            .thenExecute(() -> {
                String pattern = seen.substring(0, 4);
                helper.assertTrue("110011001100".contains(pattern), "unexpected signals " + seen);
                helper.assertTrue(pattern.repeat(5).startsWith(seen.toString()), "not regular: " + seen);
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theItemKeepsTheProgram(GameTestHelper helper) {
        helper.setBlock(CONTROLLER.below(), Blocks.STONE);
        helper.setBlock(EAST, ModBlocks.SIGNAL_CABLE);
        helper.setBlock(WEST, ModBlocks.SIGNAL_TEST_BLOCK);
        place(helper, CONTROLLER, INVERT);
        // What a creative player gets with Ctrl and the middle mouse button.
        ItemStack copy = new ItemStack(ModBlocks.PROGRAMMABLE_CONTROLLER);
        controller(helper).saveToItem(copy, helper.getLevel().registryAccess());
        helper.assertValueEqual(copy.get(ModComponents.PROGRAM), INVERT, "program in the copy");
        helper.assertFalse(copy.getOrDefault(DataComponents.BLOCK_ENTITY_DATA, CustomData.EMPTY).contains("state"),
            "the copy has the values of this controller");
        ItemStack item = breakController(helper);
        helper.assertValueEqual(item.get(ModComponents.PROGRAM), INVERT, "program in the item");
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, item);
        helper.placeAt(player, item, CONTROLLER.below(), Direction.UP);
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                helper.assertValueEqual(controller(helper).source(), INVERT, "program after placing");
                helper.assertBlockProperty(CONTROLLER, ControllerBlock.STATUS, Status.RUNNING);
                assertSignal(helper, EAST, DyeColor.BLUE, 65_535);
            })
            .thenExecute(() -> controller(helper).setSource(""))
            .thenExecute(() -> helper.assertTrue(ItemStack.isSameItemSameComponents(breakController(helper),
                new ItemStack(ModBlocks.PROGRAMMABLE_CONTROLLER)), "an empty controller does not stack with new ones"))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theProgramIsSavedAndAnyDataCanBeLoaded(GameTestHelper helper) {
        place(helper, CONTROLLER, "");
        LevelChunk chunk = helper.getLevel().getChunkAt(helper.absolutePos(CONTROLLER));
        chunk.setUnsaved(false);
        controller(helper).setSource(INVERT);
        helper.assertTrue(chunk.isUnsaved(), "the new program would not be saved");

        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        CompoundTag saved = controller(helper).saveWithFullMetadata(registries);
        helper.assertValueEqual(saved.getString("id"), "signal_industries:programmable_controller", "saved id");
        helper.assertValueEqual(saved.getInt("version"), 2, "data version");
        helper.assertValueEqual(saved.getString("program"), INVERT, "saved program");
        helper.assertValueEqual(saved.getCompound("state").getAllKeys(),
            Set.of("numbers", "switches", "timers", "counters", "pids", "lost_inputs"), "saved values");
        assertLoadsAs(helper, saved, INVERT, Status.RUNNING);
        saved.getCompound("state").put("lost_inputs", listOf("a", "x"));
        assertLoadsAs(helper, saved, INVERT, Status.WAITING);
        CompoundTag fault = new CompoundTag();
        fault.putString("kind", "DIVISION_BY_ZERO");
        fault.putInt("line", 3);
        fault.putInt("column", 5);
        saved.getCompound("state").put("fault", fault);
        assertLoadsAs(helper, saved, INVERT, Status.STOPPED);
        saved.getCompound("state").putString("fault", "?");
        saved.getCompound("state").putString("numbers", "?");
        saved.getCompound("state").putInt("lost_inputs", 5);
        assertLoadsAs(helper, saved, INVERT, Status.RUNNING);
        // As version 1 has saved it.
        saved.remove("state");
        saved.putInt("version", 1);
        assertLoadsAs(helper, saved, INVERT, Status.RUNNING);
        saved.putString("program", WRONG);
        assertLoadsAs(helper, saved, WRONG, Status.STOPPED);
        String tooLong = "#".repeat(Program.MAX_LENGTH + 1);
        saved.putString("program", tooLong);
        assertLoadsAs(helper, saved, tooLong.substring(1), Status.RUNNING);
        saved.putInt("program", 5);
        assertLoadsAs(helper, saved, "", Status.EMPTY);
        saved.remove("program");
        assertLoadsAs(helper, saved, "", Status.EMPTY);

        controller(helper).setSource("input a = white\noutput b = blue\npid c = a to 5 gain 1 derivative 1 s\nb = c");
        saved = controller(helper).saveWithFullMetadata(registries);
        saved.getCompound("state").getCompound("pids").getCompound("c").remove("last");
        controller(helper).loadWithComponents(saved, registries);
        helper.assertTrue(Double.isNaN(controller(helper).run().state().pids().get("c").lastValue()),
            "an unknown last value became a number, so the first real one would look like a sudden change");
        helper.succeed();
    }

    /** Minecraft saves only chunks that have changed, and does not see what a program does. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void onlyChangedValuesAreSaved(GameTestHelper helper) {
        helper.setBlock(WEST, device(ModBlocks.SIGNAL_TEST_BLOCK, 2, DyeColor.WHITE));
        place(helper, CONTROLLER, INVERT);
        // Another one in the same chunk.
        place(helper, CONTROLLER.above(2), INVERT);
        LevelChunk chunk = helper.getLevel().getChunkAt(helper.absolutePos(CONTROLLER));
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            // Within one tick, because Minecraft can save the chunk at any time, and other tests can use it.
            .thenExecute(() -> {
                HolderLookup.Provider registries = helper.getLevel().registryAccess();
                needsSaving(helper, chunk);
                helper.assertFalse(needsSaving(helper, chunk), "the same values would be saved again");
                List<ControllerBlockEntity> controllers = List.of(controller(helper), helper.getBlockEntity(CONTROLLER.above(2)));
                controllers.forEach(controller -> controller.run().scan(input -> new AnalogSignal(5)));
                // What "/data get block" does. It does not save the chunk.
                CompoundTag data = controller(helper).saveWithFullMetadata(registries);
                controllers.getLast().saveWithFullMetadata(registries);
                helper.assertTrue(needsSaving(helper, chunk), "the new values would not be saved");
                helper.assertFalse(needsSaving(helper, chunk), "the new values would be saved twice");
                controller(helper).loadWithComponents(data, registries);
                helper.assertFalse(needsSaving(helper, chunk), "loaded values would be saved again");
            })
            .thenSucceed();
    }

    /** Whether Minecraft would write this chunk if it saved the world now. */
    private static boolean needsSaving(GameTestHelper helper, LevelChunk chunk) {
        chunk.setUnsaved(false);
        ServerLifecycleEvents.BEFORE_SAVE.invoker().onBeforeSave(helper.getLevel().getServer(), false, false);
        return chunk.isUnsaved();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void commandsCanChangeTheProgram(GameTestHelper helper) {
        helper.setBlock(EAST, ModBlocks.SIGNAL_CABLE);
        helper.setBlock(WEST, ModBlocks.SIGNAL_TEST_BLOCK);
        place(helper, CONTROLLER, "output b = blue\nb = 7");
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertSignal(helper, EAST, DyeColor.BLUE, 7))
            .thenExecute(() -> {
                HolderLookup.Provider registries = helper.getLevel().registryAccess();
                CompoundTag data = controller(helper).saveWithFullMetadata(registries);
                data.putString("program", INVERT);
                // What "/data merge block" does.
                controller(helper).loadWithComponents(data, registries);
            })
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertSignal(helper, EAST, DyeColor.BLUE, 65_535))
            .thenSucceed();
    }

    /**
     * The first program counts its scans, so it shows that it goes on where it was. The second one would stop if
     * it ran before its input has arrived. The third one has stopped before.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = TestWorld.LOADING_TIMEOUT)
    public void programsContinueAfterReloadingTheChunk(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = remoteChunk(helper, 8000);
        BlockPos pos = chunk.getBlockAt(8, 200, 8);
        BlockPos divider = pos.above(4);
        BlockPos stopped = pos.above(8);
        int[] before = new int[1];

        level.setChunkForced(chunk.x, chunk.z, true);
        level.setBlockAndUpdate(pos, ModBlocks.PROGRAMMABLE_CONTROLLER.defaultBlockState());
        level.setBlockAndUpdate(pos.east(), ModBlocks.SIGNAL_CABLE.defaultBlockState());
        ((ControllerBlockEntity) level.getBlockEntity(pos)).setSource("output b = blue\nif b < 65000 then b = b + 1 end");
        level.setBlockAndUpdate(divider, ModBlocks.PROGRAMMABLE_CONTROLLER.defaultBlockState());
        level.setBlockAndUpdate(divider.east(), device(ModBlocks.SIGNAL_TEST_BLOCK, 1, DyeColor.WHITE));
        ((ControllerBlockEntity) level.getBlockEntity(divider)).setSource(DIVIDE);
        level.setBlockAndUpdate(stopped, ModBlocks.PROGRAMMABLE_CONTROLLER.defaultBlockState());
        ((ControllerBlockEntity) level.getBlockEntity(stopped)).setSource("output b = blue\nb = 1 / b");
        LevelChunk loaded = level.getChunk(chunk.x, chunk.z);
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertTrue(remoteSignal(helper, pos.east()) > 100, "still counting"))
            .thenExecute(() -> assertRemoteSignal(helper, divider, 30_000))
            // The lamp changes in a block tick. These start later than the signals.
            .thenWaitUntil(() -> assertTicking(helper, pos))
            .thenWaitUntil(() -> assertRemoteLamp(helper, stopped, Status.STOPPED))
            // The lamp must not stay as it was saved.
            .thenExecute(() -> level.setBlock(pos,
                level.getBlockState(pos).setValue(ControllerBlock.STATUS, Status.STOPPED), Block.UPDATE_CLIENTS))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, false))
            // The chunk stays loaded for a while, and the program goes on until the last moment.
            .thenWaitUntil(() -> {
                if (LevelSignals.of(level).part(pos) != null) {
                    before[0] = remoteSignal(helper, pos.east());
                    // As if Minecraft had just saved it. Only the program gives a reason to save it again.
                    loaded.setUnsaved(false);
                }
                assertLoaded(helper, pos, false);
            })
            .thenIdle(20)
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, true))
            .thenWaitUntil(() -> assertLoaded(helper, pos, true))
            .thenIdle(3)
            .thenExecute(() -> {
                int now = remoteSignal(helper, pos.east());
                helper.assertTrue(now >= before[0] && now <= before[0] + 10,
                    "the program did not continue: " + before[0] + " became " + now);
            })
            .thenWaitUntil(() -> assertRemoteLamp(helper, pos, Status.RUNNING))
            .thenWaitUntil(() -> helper.assertTrue(remoteSignal(helper, pos.east()) > before[0] + 3, "the program does not count"))
            .thenExecute(() -> {
                assertRemoteSignal(helper, divider, 30_000);
                assertRemoteLamp(helper, stopped, Status.STOPPED);
                ControllerBlockEntity controller = (ControllerBlockEntity) level.getBlockEntity(stopped);
                helper.assertValueEqual(controller.status(), Status.STOPPED, "status of the stopped program");
                // Starting it again helps, and it begins with 0 again.
                controller.setSource("output b = blue\nb = b + 1");
                helper.assertValueEqual(controller.run().output(0).value(), 0, "first output");
            })
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, false))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void requestsOfPlayersAreChecked(GameTestHelper helper) {
        helper.setBlock(WEST, ModBlocks.SIGNAL_TEST_BLOCK);
        place(helper, CONTROLLER, "");
        ServerPlayer player = playerAt(helper, CONTROLLER.above());
        helper.useBlock(CONTROLLER, player);
        helper.assertTrue(player.containerMenu instanceof ControllerMenu, "the menu did not open");
        ControllerMenu menu = (ControllerMenu) player.containerMenu;
        int id = menu.containerId;
        int first = controller(helper).revision();
        helper.assertValueEqual(menu.program(), new Version("", first), "program in the menu");

        ModNetworking.receive(new ApplyProgramPayload(id + 1, first, INVERT), player);
        assertUnchanged(helper, menu, "", Reply.NONE);
        ModNetworking.receive(new ApplyProgramPayload(id, first, INVERT), player);
        assertUnchanged(helper, menu, INVERT, Reply.ACCEPTED);
        int second = controller(helper).revision();
        helper.assertTrue(second != first, "the program has the same revision as before");
        ModNetworking.receive(new ApplyProgramPayload(id, first, DIVIDE), player);
        assertUnchanged(helper, menu, INVERT, Reply.OUTDATED);
        ModNetworking.receive(new ApplyProgramPayload(id, second, WRONG), player);
        assertUnchanged(helper, menu, INVERT, Reply.INVALID);
        // Refused programs cost the server as much as accepted ones, so they count as well.
        ModNetworking.receive(new ApplyProgramPayload(id, second, DIVIDE), player);
        assertUnchanged(helper, menu, INVERT, Reply.TOO_FAST);

        waitForNextRequest();
        // Within one tick, because the server closes the menu in the next one.
        int replies = menu.replyNumber();
        player.getAbilities().mayBuild = false;
        ModNetworking.receive(new ApplyProgramPayload(id, second, DIVIDE), player);
        player.getAbilities().mayBuild = true;
        Vec3 position = player.position();
        player.setPos(position.add(0, 20, 0));
        ModNetworking.receive(new ApplyProgramPayload(id, second, DIVIDE), player);
        player.setPos(position);
        assertUnchanged(helper, menu, INVERT, Reply.TOO_FAST);
        helper.assertValueEqual(menu.replyNumber(), replies, "number of replies");

        ModNetworking.receive(new ApplyProgramPayload(id, second, " "), player);
        assertUnchanged(helper, menu, " ", Reply.ACCEPTED);
        waitForNextRequest();
        player.closeContainer();
        ModNetworking.receive(new ApplyProgramPayload(id, controller(helper).revision(), DIVIDE), player);
        assertUnchanged(helper, menu, " ", Reply.ACCEPTED);
        player.server.getPlayerList().remove(player);
        helper.succeed();
    }

    /** One of them saves, the second one has to decide, and the third one only watches. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void nobodyOverwritesAnUnknownProgram(GameTestHelper helper) {
        place(helper, CONTROLLER, "# 0");
        ControllerMenu alice = new ControllerMenu(1, controller(helper), null);
        ControllerMenu bob = new ControllerMenu(2, controller(helper), null);
        ControllerMenu carol = new ControllerMenu(3, controller(helper), null);
        int known = bob.program().revision();
        for (ControllerMenu menu : List.of(alice, bob, carol)) {
            helper.assertValueEqual(menu.nextProgram(), Optional.empty(), "news without a change");
        }

        alice.apply(known, "# Alice 1");
        assertUnchanged(helper, alice, "# Alice 1", Reply.ACCEPTED);
        // Bob's request was already on its way.
        bob.apply(known, "# Bob 1");
        assertUnchanged(helper, bob, "# Alice 1", Reply.OUTDATED);
        for (ControllerMenu menu : List.of(alice, bob, carol)) {
            Version news = menu.nextProgram().orElseThrow();
            helper.assertValueEqual(news, new Version("# Alice 1", controller(helper).revision()), "news");
            helper.assertValueEqual(menu.program(), news, "program in the menu");
            helper.assertValueEqual(menu.nextProgram(), Optional.empty(), "the same news again");
        }

        // While Bob thinks about it, the program changes once more. He has not seen this one.
        int seen = bob.program().revision();
        alice.apply(seen, "# Alice 2");
        bob.apply(seen, "# Bob 1");
        assertUnchanged(helper, bob, "# Alice 2", Reply.OUTDATED);
        bob.apply(bob.nextProgram().orElseThrow().revision(), "# Bob 1");
        assertUnchanged(helper, bob, "# Bob 1", Reply.ACCEPTED);
        for (ControllerMenu menu : List.of(alice, bob, carol)) {
            helper.assertValueEqual(menu.nextProgram().orElseThrow().source(), "# Bob 1", "last program");
        }

        // Saving the same text starts the program again, so the others have to know it as well.
        carol.apply(carol.program().revision(), "# Bob 1");
        helper.assertTrue(alice.nextProgram().isPresent(), "the restart is no news");
        helper.succeed();
    }

    /** With the menus of real players, the server sends the news by itself. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void openEditorsLearnOfChangesInTheNextTick(GameTestHelper helper) {
        place(helper, CONTROLLER, "");
        ServerPlayer player = playerAt(helper, CONTROLLER.above());
        helper.useBlock(CONTROLLER, player);
        ControllerMenu menu = (ControllerMenu) player.containerMenu;
        controller(helper).setSource(INVERT);
        menu.broadcastChanges();
        helper.assertValueEqual(menu.program(), controller(helper).version(), "program in the menu");
        takePackets(player);

        // The screen has to know that a program is its own before the program arrives.
        ModNetworking.receive(new ApplyProgramPayload(menu.containerId, controller(helper).revision(), DIVIDE), player);
        helper.assertValueEqual(menu.reply(), Reply.ACCEPTED, "reply");
        menu.broadcastChanges();
        List<String> packets = takePackets(player).stream().map(packet -> switch (packet) {
            case ClientboundContainerSetDataPacket data when data.getValue() == menu.replyNumber() -> "reply";
            case ClientboundCustomPayloadPacket custom when custom.payload() instanceof ProgramPayload news
                && news.equals(new ProgramPayload(menu.containerId, controller(helper).version())) -> "program";
            default -> "";
        }).filter(packet -> !packet.isEmpty()).toList();
        helper.assertValueEqual(packets, List.of("reply", "program"), "packets");

        ProgramPayload payload = new ProgramPayload(3, new Version("ก".repeat(Program.MAX_LENGTH), Integer.MIN_VALUE));
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        ProgramPayload.CODEC.encode(buffer, payload);
        helper.assertValueEqual(ProgramPayload.CODEC.decode(buffer), payload, "longest news");
        player.server.getPlayerList().remove(player);
        helper.succeed();
    }

    /** Another controller at the same place is not the one that the player has opened. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void theMenuBelongsToOneController(GameTestHelper helper) {
        place(helper, CONTROLLER, "");
        ServerPlayer player = playerAt(helper, CONTROLLER.above());
        helper.useBlock(CONTROLLER, player);
        ControllerMenu menu = (ControllerMenu) player.containerMenu;
        helper.assertTrue(menu.stillValid(player), "the menu closes at once");
        helper.setBlock(CONTROLLER, Blocks.AIR);
        place(helper, CONTROLLER, INVERT);
        helper.assertFalse(menu.stillValid(player), "the menu of the old controller is still open");
        ModNetworking.receive(new ApplyProgramPayload(menu.containerId, controller(helper).revision(), DIVIDE), player);
        helper.assertValueEqual(controller(helper).source(), INVERT, "program");
        player.server.getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void playersWithoutBuildPermissionCannotOpenTheScreen(GameTestHelper helper) {
        place(helper, CONTROLLER, INVERT);
        ServerPlayer player = playerAt(helper, CONTROLLER.above());
        player.getAbilities().mayBuild = false;
        helper.useBlock(CONTROLLER, player);
        helper.assertTrue(player.containerMenu == player.inventoryMenu, "the menu opened");
        player.server.getPlayerList().remove(player);
        helper.succeed();
    }

    /** Thai letters take three bytes each. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void theLongestProgramFitsIntoARequestAndALongerOneIsRefused(GameTestHelper helper) {
        ApplyProgramPayload longest = new ApplyProgramPayload(3, 32_767, "ก".repeat(Program.MAX_LENGTH));
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        ApplyProgramPayload.CODEC.encode(buffer, longest);
        // The limit of ServerboundCustomPayloadPacket.
        helper.assertTrue(buffer.readableBytes() <= 32_767, "a request with " + buffer.readableBytes() + " bytes");
        helper.assertValueEqual(ApplyProgramPayload.CODEC.decode(buffer), longest, "request");

        buffer.clear();
        buffer.writeVarInt(3);
        buffer.writeVarInt(0);
        buffer.writeUtf("#".repeat(Program.MAX_LENGTH + 1));
        try {
            ApplyProgramPayload.CODEC.decode(buffer);
        } catch (DecoderException e) {
            helper.succeed();
            return;
        }
        helper.fail("The request was accepted");
    }

    /** Programs and blocks must mean the same channel by the same color. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void programsUseTheNamesOfTheDyes(GameTestHelper helper) {
        List<String> dyes = Arrays.stream(DyeColor.values()).map(DyeColor::getName).toList();
        helper.assertValueEqual(Channels.NAMES, dyes, "names of the channels");
        for (DyeColor dye : DyeColor.values()) {
            helper.assertValueEqual(Channels.NAMES.get(dye.getId()), dye.getName(), "name of channel " + dye.getId());
        }
        helper.succeed();
    }

    /** The program sees the level of the tank on white and controls the pump on blue. */
    private static void placeTankControl(GameTestHelper helper, long supply, long tank, String program) {
        helper.setBlock(SUPPLY, ModBlocks.FLUID_TANK);
        helper.setBlock(TANK, ModBlocks.FLUID_TANK);
        move(helper, SUPPLY, supply);
        move(helper, TANK, tank);
        helper.setBlock(PUMP, ModBlocks.WATER_PUMP.defaultBlockState()
            .setValue(WaterPumpBlock.FACING, Direction.EAST).setValue(SignalDeviceBlock.CHANNEL, DyeColor.BLUE));
        helper.setBlock(TANK.above(), ModBlocks.SIGNAL_CABLE);
        place(helper, PUMP.above(), program);
    }

    /** Takes water from the tank for one tick, in percent of what the pump can move. The supply never runs out. */
    private static void moveBack(GameTestHelper helper, int percent) {
        long amount = WaterPumpBlock.MAX_DROPLETS_PER_TICK * percent / 100;
        move(helper, TANK, -amount);
        move(helper, SUPPLY, amount);
    }

    private static void assertClose(GameTestHelper helper, long actual, long expected, long tolerance) {
        helper.assertTrue(Math.abs(actual - expected) <= tolerance,
            "expected about " + expected + " droplets, but there are " + actual);
    }

    private static void place(GameTestHelper helper, BlockPos pos, String program) {
        helper.setBlock(pos, ModBlocks.PROGRAMMABLE_CONTROLLER);
        ControllerBlockEntity controller = helper.getBlockEntity(pos);
        controller.setSource(program);
    }

    private static ControllerBlockEntity controller(GameTestHelper helper) {
        return helper.getBlockEntity(CONTROLLER);
    }

    /** Returns the dropped item. */
    private static ItemStack breakController(GameTestHelper helper) {
        helper.getLevel().destroyBlock(helper.absolutePos(CONTROLLER), true);
        List<ItemEntity> drops = helper.getEntities(EntityType.ITEM, CONTROLLER, 2);
        helper.assertValueEqual(drops.size(), 1, "dropped items");
        ItemStack item = drops.getFirst().getItem().copy();
        drops.getFirst().discard();
        return item;
    }

    @SuppressWarnings("removal") // There is no other mock player that can open menus.
    private static ServerPlayer playerAt(GameTestHelper helper, BlockPos pos) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setPos(Vec3.atBottomCenterOf(helper.absolutePos(pos)));
        return player;
    }

    private static void assertUnchanged(GameTestHelper helper, ControllerMenu menu, String program, Reply reply) {
        helper.assertValueEqual(controller(helper).source(), program, "program");
        helper.assertValueEqual(menu.reply(), reply, "reply");
    }

    private static void assertStatus(GameTestHelper helper, ControllerMenu menu, Status expected) {
        helper.assertBlockProperty(CONTROLLER, ControllerBlock.STATUS, expected);
        helper.assertValueEqual(menu.status(), expected, "status in the menu");
    }

    private static void assertLoadsAs(GameTestHelper helper, CompoundTag saved, String program, Status status) {
        ControllerBlockEntity loaded = (ControllerBlockEntity) BlockEntity.loadStatic(
            helper.absolutePos(CONTROLLER), helper.getBlockState(CONTROLLER), saved, helper.getLevel().registryAccess());
        helper.assertValueEqual(loaded.source(), program, "loaded program");
        helper.assertValueEqual(loaded.status(), status, "status after loading");
    }

    private static ListTag listOf(String... texts) {
        ListTag list = new ListTag();
        for (String text : texts) {
            list.add(StringTag.valueOf(text));
        }
        return list;
    }

    private static void assertSignal(GameTestHelper helper, BlockPos pos, DyeColor channel, int expected) {
        helper.assertValueEqual(signal(helper, pos, channel), expected, channel + " signal at " + pos);
    }

    private static int signal(GameTestHelper helper, BlockPos pos, DyeColor channel) {
        return LevelSignals.of(helper.getLevel()).part(helper.absolutePos(pos))
            .node(Direction.UP).signal(channel.getId()).value();
    }

    /** Takes an absolute position. */
    private static int remoteSignal(GameTestHelper helper, BlockPos pos) {
        assertLoaded(helper, pos, true);
        return LevelSignals.of(helper.getLevel()).part(pos).node(Direction.UP).signal(DyeColor.BLUE.getId()).value();
    }

    private static void assertRemoteSignal(GameTestHelper helper, BlockPos pos, int expected) {
        helper.assertValueEqual(remoteSignal(helper, pos), expected, "blue signal at " + pos);
    }

    /** Takes an absolute position. */
    private static void assertRemoteLamp(GameTestHelper helper, BlockPos pos, Status expected) {
        assertLoaded(helper, pos, true);
        helper.assertValueEqual(helper.getLevel().getBlockState(pos).getValue(ControllerBlock.STATUS), expected, "lamp");
    }

    private static long amount(GameTestHelper helper, BlockPos tank) {
        FluidTankBlockEntity blockEntity = helper.getBlockEntity(tank);
        return blockEntity.storage().getAmount();
    }

    /** Adds water, or removes it if the amount is negative. */
    private static void move(GameTestHelper helper, BlockPos tank, long amount) {
        FluidTankBlockEntity blockEntity = helper.getBlockEntity(tank);
        FluidVariant water = FluidVariant.of(Fluids.WATER);
        try (Transaction transaction = Transaction.openOuter()) {
            long moved = amount > 0 ? blockEntity.storage().insert(water, amount, transaction)
                : -blockEntity.storage().extract(water, -amount, transaction);
            helper.assertValueEqual(moved, amount, "moved water");
            transaction.commit();
        }
    }
}
