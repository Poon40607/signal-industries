package dev.signalindustries.gametest;

import static dev.signalindustries.gametest.TestWorld.assertLoaded;
import static dev.signalindustries.gametest.TestWorld.assertTicking;
import static dev.signalindustries.gametest.TestWorld.device;
import static dev.signalindustries.gametest.TestWorld.remoteChunk;

import dev.signalindustries.block.LevelDeviceBlock;
import dev.signalindustries.block.SignalCableBlock;
import dev.signalindustries.block.SignalDeviceBlock;
import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.signal.LevelSignals;
import java.util.HashSet;
import java.util.Set;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

/** Runs cables, signal test blocks and redstone outputs together in a real dedicated-server world. */
public final class SignalNetworkGameTest implements FabricGameTest {
    /** Longer than any signal in these tests needs to arrive. */
    private static final int SETTLE_TICKS = 6;

    private static final BlockPos SOURCE = new BlockPos(1, 2, 3);
    private static final BlockPos OUTPUT = new BlockPos(5, 2, 3);
    /** The middle one of the three cables between the source and the output. */
    private static final BlockPos MIDDLE = new BlockPos(3, 2, 3);

    @GameTest(template = EMPTY_STRUCTURE)
    public void cablesCarryTheLevelToRedstone(GameTestHelper helper) {
        BlockPos wire = OUTPUT.east();
        helper.setBlock(wire.below(), Blocks.STONE);
        helper.setBlock(wire, Blocks.REDSTONE_WIRE);
        placeLine(helper, 9);
        helper.startSequence()
            .thenWaitUntil(() -> {
                assertPower(helper, OUTPUT, 9);
                helper.assertBlockProperty(wire, RedStoneWireBlock.POWER, 9);
            })
            .thenExecute(() -> helper.useBlock(SOURCE, helper.makeMockPlayer(GameType.SURVIVAL)))
            .thenWaitUntil(() -> {
                assertPower(helper, OUTPUT, 10);
                helper.assertBlockProperty(wire, RedStoneWireBlock.POWER, 10);
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void changingTheLevelDoesNotInterruptTheSignal(GameTestHelper helper) {
        placeLine(helper, 9);
        helper.startSequence()
            .thenWaitUntil(() -> assertPower(helper, OUTPUT, 9))
            .thenExecute(() -> helper.useBlock(SOURCE, helper.makeMockPlayer(GameType.SURVIVAL)))
            .thenExecuteFor(SETTLE_TICKS, () -> helper.assertBlockProperty(OUTPUT, LevelDeviceBlock.POWER,
                power -> power == 9 || power == 10, "expected no dropout"))
            .thenExecute(() -> assertPower(helper, OUTPUT, 10))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void breakingACableCutsTheSignalAndRepairingRestoresIt(GameTestHelper helper) {
        placeLine(helper, 12);
        helper.startSequence()
            .thenWaitUntil(() -> assertPower(helper, OUTPUT, 12))
            .thenExecute(() -> helper.destroyBlock(MIDDLE))
            .thenWaitUntil(() -> assertPower(helper, OUTPUT, 0))
            .thenExecute(() -> helper.setBlock(MIDDLE, ModBlocks.SIGNAL_CABLE))
            .thenWaitUntil(() -> assertPower(helper, OUTPUT, 12))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void removingTheSourceRemovesTheSignal(GameTestHelper helper) {
        placeLine(helper, 12);
        helper.startSequence()
            .thenWaitUntil(() -> assertPower(helper, OUTPUT, 12))
            .thenExecute(() -> helper.destroyBlock(SOURCE))
            .thenWaitUntil(() -> assertPower(helper, OUTPUT, 0))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void pistonsMoveCables(GameTestHelper helper) {
        BlockPos piston = MIDDLE.north();
        placeLine(helper, 10);
        helper.setBlock(piston, Blocks.STICKY_PISTON.defaultBlockState()
            .setValue(DirectionalBlock.FACING, Direction.SOUTH));
        helper.startSequence()
            .thenWaitUntil(() -> assertPower(helper, OUTPUT, 10))
            .thenExecute(() -> helper.setBlock(piston.north(), Blocks.REDSTONE_BLOCK))
            .thenWaitUntil(() -> {
                helper.assertBlockPresent(ModBlocks.SIGNAL_CABLE, MIDDLE.south());
                assertPower(helper, OUTPUT, 0);
            })
            .thenExecute(() -> helper.setBlock(piston.north(), Blocks.AIR))
            .thenWaitUntil(() -> {
                helper.assertBlockPresent(ModBlocks.SIGNAL_CABLE, MIDDLE);
                assertPower(helper, OUTPUT, 10);
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theStrongestSourceWins(GameTestHelper helper) {
        placeLine(helper, 4);
        helper.setBlock(MIDDLE.north(), device(ModBlocks.SIGNAL_TEST_BLOCK, 11, DyeColor.WHITE));
        helper.setBlock(MIDDLE.south(), device(ModBlocks.SIGNAL_TEST_BLOCK, 7, DyeColor.WHITE));
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertPower(helper, OUTPUT, 11))
            .thenExecute(() -> helper.destroyBlock(MIDDLE.north()))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertPower(helper, OUTPUT, 7))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void allSixteenChannelsShareOneCable(GameTestHelper helper) {
        // A floor of cables with a source below and an output above for each color.
        for (DyeColor color : DyeColor.values()) {
            BlockPos cable = channelCell(color);
            helper.setBlock(cable, ModBlocks.SIGNAL_CABLE);
            // White gets 0, so an output that reads a wrong channel cannot go unnoticed.
            helper.setBlock(cable.below(), device(ModBlocks.SIGNAL_TEST_BLOCK, color.getId(), color));
            helper.setBlock(cable.above(), device(ModBlocks.REDSTONE_OUTPUT, 0, color));
        }
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                for (DyeColor color : DyeColor.values()) {
                    assertPower(helper, channelCell(color).above(), color.getId());
                }
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void dyeSelectsTheChannel(GameTestHelper helper) {
        placeLine(helper, 6);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        ItemStack dye = new ItemStack(DyeItem.byColor(DyeColor.RED));
        player.setItemInHand(InteractionHand.MAIN_HAND, dye);
        helper.startSequence()
            .thenWaitUntil(() -> assertPower(helper, OUTPUT, 6))
            .thenExecute(() -> helper.useBlock(SOURCE, player))
            .thenWaitUntil(() -> assertPower(helper, OUTPUT, 0))
            .thenExecute(() -> helper.useBlock(OUTPUT, player))
            .thenWaitUntil(() -> assertPower(helper, OUTPUT, 6))
            .thenExecute(() -> {
                helper.assertBlockProperty(SOURCE, SignalDeviceBlock.CHANNEL, DyeColor.RED);
                helper.assertBlockProperty(OUTPUT, SignalDeviceBlock.CHANNEL, DyeColor.RED);
                assertPower(helper, SOURCE, 6);
                helper.assertValueEqual(dye.getCount(), 1, "dyes left");
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void playersWithoutBuildPermissionCannotSelectTheChannel(GameTestHelper helper) {
        helper.setBlock(OUTPUT, ModBlocks.REDSTONE_OUTPUT);
        Player player = helper.makeMockPlayer(GameType.ADVENTURE);
        player.getAbilities().mayBuild = false;
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(DyeItem.byColor(DyeColor.RED)));
        helper.useBlock(OUTPUT, player);
        helper.assertBlockProperty(OUTPUT, SignalDeviceBlock.CHANNEL, DyeColor.WHITE);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void adjacentDevicesConnectOnEverySideWithoutACable(GameTestHelper helper) {
        helper.setBlock(MIDDLE, device(ModBlocks.SIGNAL_TEST_BLOCK, 5, DyeColor.WHITE));
        for (Direction side : Direction.values()) {
            helper.setBlock(MIDDLE.relative(side), ModBlocks.REDSTONE_OUTPUT);
        }
        helper.succeedWhen(() -> {
            for (Direction side : Direction.values()) {
                assertPower(helper, MIDDLE.relative(side), 5);
            }
        });
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void devicesDoNotJoinTheNetworksAroundThem(GameTestHelper helper) {
        placeLine(helper, 9);
        helper.setBlock(OUTPUT.east(), ModBlocks.SIGNAL_CABLE);
        helper.setBlock(OUTPUT.east().above(), ModBlocks.REDSTONE_OUTPUT);
        helper.startSequence()
            .thenWaitUntil(() -> assertPower(helper, OUTPUT, 9))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertPower(helper, OUTPUT.east().above(), 0))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void cableShapeFollowsItsNeighbours(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        helper.setBlock(MIDDLE.below(), Blocks.STONE);
        helper.setBlock(MIDDLE.east(), ModBlocks.REDSTONE_OUTPUT);
        helper.placeAt(player, new ItemStack(ModBlocks.SIGNAL_CABLE), MIDDLE.below(), Direction.UP);
        assertConnections(helper, MIDDLE, Direction.EAST);
        helper.setBlock(MIDDLE.above(), ModBlocks.SIGNAL_CABLE);
        assertConnections(helper, MIDDLE, Direction.EAST, Direction.UP);
        helper.destroyBlock(MIDDLE.east());
        assertConnections(helper, MIDDLE, Direction.UP);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void cableShapeRotatesWithStructures(GameTestHelper helper) {
        BlockState north = ModBlocks.SIGNAL_CABLE.defaultBlockState().setValue(SignalCableBlock.NORTH, true);
        BlockState east = ModBlocks.SIGNAL_CABLE.defaultBlockState().setValue(SignalCableBlock.EAST, true);
        helper.assertValueEqual(north.rotate(Rotation.CLOCKWISE_90), east, "rotated cable");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void cablesAndOutputsDropThemselves(GameTestHelper helper) {
        helper.setBlock(SOURCE, ModBlocks.SIGNAL_CABLE);
        helper.setBlock(OUTPUT, ModBlocks.REDSTONE_OUTPUT);
        helper.getLevel().destroyBlock(helper.absolutePos(SOURCE), true);
        helper.getLevel().destroyBlock(helper.absolutePos(OUTPUT), true);
        helper.assertItemEntityPresent(ModBlocks.SIGNAL_CABLE.asItem(), SOURCE, 1.5);
        helper.assertItemEntityPresent(ModBlocks.REDSTONE_OUTPUT.asItem(), OUTPUT, 1.5);
        helper.succeed();
    }

    /** Pins the saved form: changing an id, property or color name would break existing worlds. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void savedStateFormatIsStable(GameTestHelper helper) {
        CompoundTag output = NbtUtils.writeBlockState(device(ModBlocks.REDSTONE_OUTPUT, 3, DyeColor.LIGHT_BLUE));
        helper.assertValueEqual(output.getString("Name"), "signal_industries:redstone_output", "saved id");
        helper.assertValueEqual(output.getCompound("Properties").getString("channel"), "light_blue", "saved channel");

        CompoundTag cable = NbtUtils.writeBlockState(
            ModBlocks.SIGNAL_CABLE.defaultBlockState().setValue(SignalCableBlock.UP, true));
        helper.assertValueEqual(cable.getString("Name"), "signal_industries:signal_cable", "saved id");
        helper.assertValueEqual(cable.getCompound("Properties").getString("up"), "true", "saved connection");
        helper.succeed();
    }

    /** Test blocks saved by M001 have no channel. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void testBlocksSavedWithoutAChannelLoadAsWhite(GameTestHelper helper) {
        CompoundTag saved = NbtUtils.writeBlockState(device(ModBlocks.SIGNAL_TEST_BLOCK, 7, DyeColor.RED));
        saved.getCompound("Properties").remove("channel");
        helper.assertValueEqual(
            NbtUtils.readBlockState(helper.getLevel().holderLookup(Registries.BLOCK), saved),
            device(ModBlocks.SIGNAL_TEST_BLOCK, 7, DyeColor.WHITE), "loaded state");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 1200)
    public void reloadingAChunkKeepsTheSignalWithoutFlicker(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = remoteChunk(helper, 1000);
        BlockPos source = chunk.getBlockAt(6, 200, 8);
        BlockPos output = chunk.getBlockAt(8, 200, 8);

        level.setChunkForced(chunk.x, chunk.z, true);
        level.setBlockAndUpdate(source, device(ModBlocks.SIGNAL_TEST_BLOCK, 11, DyeColor.WHITE));
        level.setBlockAndUpdate(source.east(), ModBlocks.SIGNAL_CABLE.defaultBlockState());
        level.setBlockAndUpdate(output, ModBlocks.REDSTONE_OUTPUT.defaultBlockState());
        helper.startSequence()
            .thenWaitUntil(() -> assertRemotePower(helper, output, 11))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, false))
            .thenWaitUntil(() -> assertLoaded(helper, output, false))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, true))
            .thenWaitUntil(() -> assertLoaded(helper, output, true))
            .thenExecuteFor(40, () -> assertRemotePower(helper, output, 11))
            .thenWaitUntil(() -> assertTicking(helper, output))
            // The network must work again, not just look right, and without the delay for loading.
            .thenExecute(() -> level.setBlockAndUpdate(source, device(ModBlocks.SIGNAL_TEST_BLOCK, 4, DyeColor.WHITE)))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertRemotePower(helper, output, 4))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, false))
            .thenSucceed();
    }

    /** A long line spans chunks that load at different times. */
    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 1200)
    public void outputsKeepTheirLevelUntilALaterSourceLoads(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = remoteChunk(helper, 3000);
        BlockPos source = chunk.getBlockAt(6, 200, 8);
        BlockPos output = source.east();
        BlockState sourceState = device(ModBlocks.SIGNAL_TEST_BLOCK, 11, DyeColor.WHITE);

        level.setChunkForced(chunk.x, chunk.z, true);
        level.setBlockAndUpdate(source, sourceState);
        level.setBlockAndUpdate(output, ModBlocks.REDSTONE_OUTPUT.defaultBlockState());
        helper.startSequence()
            .thenWaitUntil(() -> assertRemotePower(helper, output, 11))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, false))
            .thenWaitUntil(() -> assertLoaded(helper, output, false))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, true))
            .thenWaitUntil(() -> assertLoaded(helper, output, true))
            // Take the source out of the network as if its chunk were not loaded yet.
            .thenExecute(() -> LevelSignals.blockRemoved(level, source))
            .thenWaitUntil(() -> assertTicking(helper, output))
            .thenExecuteFor(10, () -> assertRemotePower(helper, output, 11))
            .thenExecute(() -> LevelSignals.blockPlaced(level, source, sourceState))
            .thenExecuteFor(40, () -> assertRemotePower(helper, output, 11))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, false))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 4000)
    public void networksAcrossChunksFollowLoadingWithoutCausingIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos near = remoteChunk(helper, 2000);
        // Chunks around a loaded one stay in memory, and their blocks stay connected. This is the
        // closest chunk that is really unloaded while the near one is forced to stay.
        int distance = ChunkLevel.MAX_LEVEL - ChunkLevel.byStatus(FullChunkStatus.ENTITY_TICKING) + 1;
        ChunkPos far = new ChunkPos(near.x + distance, near.z);
        BlockPos output = near.getBlockAt(15, 200, 8);
        BlockPos source = far.getBlockAt(1, 200, 8);
        Set<ChunkPos> loadedChunks = new HashSet<>();
        ServerChunkEvents.CHUNK_LOAD.register((world, chunk) -> loadedChunks.add(chunk.getPos()));

        forceChunks(level, near, far, true);
        level.setBlockAndUpdate(source, device(ModBlocks.SIGNAL_TEST_BLOCK, 13, DyeColor.WHITE));
        for (BlockPos cable : BlockPos.betweenClosed(output.east(), source.west())) {
            level.setBlockAndUpdate(cable, ModBlocks.SIGNAL_CABLE.defaultBlockState());
        }
        level.setBlockAndUpdate(output, ModBlocks.REDSTONE_OUTPUT.defaultBlockState());
        helper.startSequence()
            .thenWaitUntil(() -> assertRemotePower(helper, output, 13))

            // Only the chunk with the source leaves.
            .thenExecute(() -> {
                forceChunks(level, near, far, false);
                level.setChunkForced(near.x, near.z, true);
            })
            .thenWaitUntil(() -> assertLoaded(helper, source, false))
            .thenWaitUntil(() -> assertRemotePower(helper, output, 0))
            .thenExecute(() -> forceChunks(level, near, far, true))
            .thenWaitUntil(() -> assertRemotePower(helper, output, 13))

            // Everything leaves, and only the chunk with the output returns.
            .thenExecute(() -> forceChunks(level, near, far, false))
            .thenWaitUntil(() -> {
                assertLoaded(helper, output, false);
                assertLoaded(helper, source, false);
            })
            .thenExecute(() -> {
                loadedChunks.clear();
                level.setChunkForced(near.x, near.z, true);
            })
            .thenWaitUntil(() -> assertRemotePower(helper, output, 0))
            .thenExecute(() -> helper.assertFalse(loadedChunks.contains(new ChunkPos(near.x + 3, near.z)),
                "a cable loaded the chunk next to it"))
            .thenExecute(() -> forceChunks(level, near, far, true))
            .thenWaitUntil(() -> assertRemotePower(helper, output, 13))
            .thenExecute(() -> forceChunks(level, near, far, false))
            .thenSucceed();
    }

    /** Forcing a chunk also loads those up to two chunks away. */
    private static void forceChunks(ServerLevel level, ChunkPos from, ChunkPos to, boolean forced) {
        for (int x = from.x; x < to.x; x += 5) {
            level.setChunkForced(x, from.z, forced);
        }
        level.setChunkForced(to.x, to.z, forced);
    }

    private static void placeLine(GameTestHelper helper, int power) {
        helper.setBlock(SOURCE, device(ModBlocks.SIGNAL_TEST_BLOCK, power, DyeColor.WHITE));
        for (BlockPos cable : BlockPos.betweenClosed(SOURCE.east(), OUTPUT.west())) {
            helper.setBlock(cable, ModBlocks.SIGNAL_CABLE);
        }
        helper.setBlock(OUTPUT, ModBlocks.REDSTONE_OUTPUT);
    }

    private static BlockPos channelCell(DyeColor color) {
        return new BlockPos(2 + color.getId() % 4, 3, 2 + color.getId() / 4);
    }

    private static void assertPower(GameTestHelper helper, BlockPos pos, int expected) {
        helper.assertBlockProperty(pos, LevelDeviceBlock.POWER, expected);
    }

    /** For positions outside the test structure. Never loads a chunk. */
    private static void assertRemotePower(GameTestHelper helper, BlockPos pos, int expected) {
        assertLoaded(helper, pos, true);
        helper.assertValueEqual(helper.getLevel().getBlockState(pos).getValue(LevelDeviceBlock.POWER), expected, "power");
    }

    private static void assertConnections(GameTestHelper helper, BlockPos pos, Direction... expected) {
        for (Direction side : Direction.values()) {
            helper.assertBlockProperty(pos, SignalCableBlock.PROPERTY_BY_DIRECTION.get(side), Set.of(expected).contains(side));
        }
    }
}
