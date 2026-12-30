package dev.signalindustries.gametest;

import static dev.signalindustries.gametest.TestWorld.assertLoaded;
import static dev.signalindustries.gametest.TestWorld.assertTicking;
import static dev.signalindustries.gametest.TestWorld.device;
import static dev.signalindustries.gametest.TestWorld.remoteChunk;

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
import dev.signalindustries.menu.ControllerMenu;
import dev.signalindustries.menu.ControllerMenu.Reply;
import dev.signalindustries.network.ApplyProgramPayload;
import dev.signalindustries.network.ModNetworking;
import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.registry.ModComponents;
import dev.signalindustries.signal.LevelSignals;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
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
    /** Includes the time that a program waits before its first scan. */
    private static final int SETTLE_TICKS = 16;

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
                assertSignal(helper, EAST, DyeColor.WHITE, 0);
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
        place(helper, CONTROLLER, "");
        ControllerMenu menu = new ControllerMenu(1, controller(helper));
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
                assertSignal(helper, EAST, DyeColor.BLUE, 0);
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
        ControllerMenu menu = new ControllerMenu(1, controller(helper));
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                assertStatus(helper, menu, Status.RUNNING);
                assertSignal(helper, EAST, DyeColor.BLUE, 30_000);
                helper.assertValueEqual(menu.signal(DyeColor.WHITE.getId()), 4369, "input in the menu");
                helper.assertValueEqual(menu.signal(DyeColor.BLUE.getId()), 30_000, "output in the menu");
                helper.assertValueEqual(menu.signal(DyeColor.RED.getId()), 0, "unused channel in the menu");
            })
            .thenExecute(() -> helper.destroyBlock(WEST))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                assertStatus(helper, menu, Status.STOPPED);
                assertSignal(helper, EAST, DyeColor.BLUE, 0);
                helper.assertValueEqual(menu.fault(),
                    Optional.of(new ProgramError(ProgramError.Kind.DIVISION_BY_ZERO, 3, 15, List.of())), "fault");
            })
            .thenExecute(() -> helper.setBlock(WEST, device(ModBlocks.SIGNAL_TEST_BLOCK, 1, DyeColor.WHITE)))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertStatus(helper, menu, Status.STOPPED))
            .thenExecute(() -> controller(helper).setSource(DIVIDE))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                assertStatus(helper, menu, Status.RUNNING);
                assertSignal(helper, EAST, DyeColor.BLUE, 30_000);
            })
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
        place(helper, CONTROLLER, INVERT);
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
        helper.assertValueEqual(saved.getInt("version"), 1, "data version");
        helper.assertValueEqual(saved.getString("program"), INVERT, "saved program");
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
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void commandsCanChangeTheProgram(GameTestHelper helper) {
        helper.setBlock(EAST, ModBlocks.SIGNAL_CABLE);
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
     * The output of the first program rises for 200 ticks after every start, so it shows that the program
     * has started again. The second one stops if it runs before its input has arrived.
     */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 2400)
    public void theProgramStartsAgainAfterReloadingTheChunk(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = remoteChunk(helper, 8000);
        BlockPos pos = chunk.getBlockAt(8, 200, 8);
        BlockPos divider = pos.above(4);
        String program = "output b = blue\nvar n = 0\nif n < 200 then\nn = n + 1\nend\nb = n * 100";

        level.setChunkForced(chunk.x, chunk.z, true);
        level.setBlockAndUpdate(pos, ModBlocks.PROGRAMMABLE_CONTROLLER.defaultBlockState());
        level.setBlockAndUpdate(pos.east(), ModBlocks.SIGNAL_CABLE.defaultBlockState());
        ((ControllerBlockEntity) level.getBlockEntity(pos)).setSource(program);
        level.setBlockAndUpdate(divider, ModBlocks.PROGRAMMABLE_CONTROLLER.defaultBlockState());
        level.setBlockAndUpdate(divider.east(), device(ModBlocks.SIGNAL_TEST_BLOCK, 1, DyeColor.WHITE));
        ((ControllerBlockEntity) level.getBlockEntity(divider)).setSource(DIVIDE);
        helper.startSequence()
            .thenWaitUntil(() -> assertRemoteSignal(helper, pos.east(), 20_000))
            .thenExecute(() -> assertRemoteSignal(helper, divider, 30_000))
            // The lamp changes in a block tick. These start later than the signals.
            .thenWaitUntil(() -> assertTicking(helper, pos))
            .thenWaitUntil(() -> assertRemoteLamp(helper, pos, Status.RUNNING))
            // Loading starts a stopped program again, so its lamp must not stay as it was saved.
            .thenExecute(() -> level.setBlock(pos,
                level.getBlockState(pos).setValue(ControllerBlock.STATUS, Status.STOPPED), Block.UPDATE_CLIENTS))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, false))
            .thenWaitUntil(() -> assertLoaded(helper, pos, false))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, true))
            .thenWaitUntil(() -> assertLoaded(helper, pos, true))
            .thenExecute(() -> {
                int signal = remoteSignal(helper, pos.east());
                helper.assertTrue(signal < 20_000, "the program did not start again: " + signal);
            })
            .thenWaitUntil(() -> assertRemoteLamp(helper, pos, Status.RUNNING))
            .thenWaitUntil(() -> assertRemoteSignal(helper, pos.east(), 20_000))
            .thenExecute(() -> assertRemoteSignal(helper, divider, 30_000))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, false))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void requestsOfPlayersAreChecked(GameTestHelper helper) {
        place(helper, CONTROLLER, "");
        ServerPlayer player = playerAt(helper, CONTROLLER.above());
        helper.useBlock(CONTROLLER, player);
        helper.assertTrue(player.containerMenu instanceof ControllerMenu, "the menu did not open");
        ControllerMenu menu = (ControllerMenu) player.containerMenu;
        int id = menu.containerId;
        int first = controller(helper).revision();
        helper.assertValueEqual(menu.revision(), first, "revision in the menu");

        helper.startSequence()
            .thenExecute(() -> {
                ModNetworking.receive(new ApplyProgramPayload(id + 1, first, INVERT), player);
                assertUnchanged(helper, menu, "", Reply.NONE);
                ModNetworking.receive(new ApplyProgramPayload(id, first, INVERT), player);
                assertUnchanged(helper, menu, INVERT, Reply.ACCEPTED);
                helper.assertValueEqual(menu.revision(), ControllerBlockEntity.nextRevision(first), "new revision");
                ModNetworking.receive(new ApplyProgramPayload(id, menu.revision(), DIVIDE), player);
                assertUnchanged(helper, menu, INVERT, Reply.TOO_FAST);
            })
            .thenIdle(ModNetworking.REQUEST_INTERVAL)
            .thenExecute(() -> {
                ModNetworking.receive(new ApplyProgramPayload(id, first, DIVIDE), player);
                assertUnchanged(helper, menu, INVERT, Reply.OUTDATED);
            })
            .thenIdle(ModNetworking.REQUEST_INTERVAL)
            .thenExecute(() -> {
                ModNetworking.receive(new ApplyProgramPayload(id, menu.revision(), WRONG), player);
                assertUnchanged(helper, menu, INVERT, Reply.INVALID);
                helper.assertBlockProperty(CONTROLLER, ControllerBlock.STATUS, Status.RUNNING);
                // Refused programs cost the server as much as accepted ones, so they count as well.
                ModNetworking.receive(new ApplyProgramPayload(id, menu.revision(), DIVIDE), player);
                assertUnchanged(helper, menu, INVERT, Reply.TOO_FAST);
            })
            .thenIdle(ModNetworking.REQUEST_INTERVAL)
            .thenExecute(() -> {
                // Within one tick, because the server closes the menu in the next one.
                int replies = menu.replyNumber();
                player.getAbilities().mayBuild = false;
                ModNetworking.receive(new ApplyProgramPayload(id, menu.revision(), DIVIDE), player);
                player.getAbilities().mayBuild = true;
                Vec3 position = player.position();
                player.setPos(position.add(0, 20, 0));
                ModNetworking.receive(new ApplyProgramPayload(id, menu.revision(), DIVIDE), player);
                player.setPos(position);
                assertUnchanged(helper, menu, INVERT, Reply.TOO_FAST);
                helper.assertValueEqual(menu.replyNumber(), replies, "number of replies");

                ModNetworking.receive(new ApplyProgramPayload(id, menu.revision(), " "), player);
                assertUnchanged(helper, menu, " ", Reply.ACCEPTED);
            })
            .thenIdle(ModNetworking.REQUEST_INTERVAL)
            .thenExecute(() -> {
                player.closeContainer();
                ModNetworking.receive(new ApplyProgramPayload(id, menu.revision(), DIVIDE), player);
                assertUnchanged(helper, menu, " ", Reply.ACCEPTED);
                player.server.getPlayerList().remove(player);
            })
            .thenSucceed();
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
        helper.assertValueEqual(menu.revision(), controller(helper).revision(), "revision in the menu");
    }

    private static void assertLoadsAs(GameTestHelper helper, CompoundTag saved, String program, Status status) {
        ControllerBlockEntity loaded = (ControllerBlockEntity) BlockEntity.loadStatic(
            helper.absolutePos(CONTROLLER), helper.getBlockState(CONTROLLER), saved, helper.getLevel().registryAccess());
        helper.assertValueEqual(loaded.source(), program, "loaded program");
        helper.assertValueEqual(loaded.status(), status, "status after loading");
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
