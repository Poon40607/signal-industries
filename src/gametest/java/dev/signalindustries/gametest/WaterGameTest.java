package dev.signalindustries.gametest;

import static dev.signalindustries.gametest.TestWorld.assertLoaded;
import static dev.signalindustries.gametest.TestWorld.assertSignal;
import static dev.signalindustries.gametest.TestWorld.device;
import static dev.signalindustries.gametest.TestWorld.remoteChunk;

import dev.signalindustries.block.FluidTankBlockEntity;
import dev.signalindustries.block.LevelDeviceBlock;
import dev.signalindustries.block.SignalCableBlock;
import dev.signalindustries.block.SignalDeviceBlock;
import dev.signalindustries.block.WaterPumpBlock;
import dev.signalindustries.registry.ModBlocks;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Runs tanks and pumps in a real dedicated-server world. Amounts are in droplets, 81000 per bucket. */
public final class WaterGameTest implements FabricGameTest {
    private static final long BUCKET = FluidConstants.BUCKET;
    private static final long CAPACITY = FluidTankBlockEntity.CAPACITY;
    private static final int SETTLE_TICKS = 6;

    /** The pump between them moves water from FIRST to SECOND. */
    private static final BlockPos FIRST = new BlockPos(2, 2, 3);
    private static final BlockPos PUMP = FIRST.east();
    private static final BlockPos SECOND = PUMP.east();
    private static final BlockPos CONTROL = PUMP.above();

    @GameTest(template = EMPTY_STRUCTURE)
    public void bucketsFillAndEmptyTheTank(GameTestHelper helper) {
        helper.setBlock(FIRST, ModBlocks.FLUID_TANK);
        Player player = playerWith(helper, GameType.SURVIVAL, Items.WATER_BUCKET);
        helper.useBlock(FIRST, player);
        assertAmount(helper, FIRST, BUCKET);
        helper.assertTrue(player.getMainHandItem().is(Items.BUCKET), "the bucket was not emptied");
        helper.useBlock(FIRST, player);
        assertAmount(helper, FIRST, 0);
        helper.assertTrue(player.getMainHandItem().is(Items.WATER_BUCKET), "the bucket was not filled");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void bucketsThatDoNotFitAreKept(GameTestHelper helper) {
        placeTank(helper, FIRST, 0);
        assertBucketIsKept(helper, Items.LAVA_BUCKET, 0);
        fill(tank(helper, FIRST), CAPACITY - 1);
        assertBucketIsKept(helper, Items.WATER_BUCKET, CAPACITY - 1);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void playersWithoutBuildPermissionCannotUseTheTank(GameTestHelper helper) {
        placeTank(helper, FIRST, BUCKET);
        Player player = playerWith(helper, GameType.ADVENTURE, Items.WATER_BUCKET);
        player.getAbilities().mayBuild = false;
        helper.useBlock(FIRST, player);
        assertAmount(helper, FIRST, BUCKET);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theTankSendsItsExactLevel(GameTestHelper helper) {
        placeTank(helper, FIRST, 1);
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertLevel(helper, 1, 1))
            .thenExecute(() -> fill(tank(helper, FIRST), CAPACITY / 2 - 1))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertLevel(helper, 32_767, 8))
            .thenExecute(() -> fill(tank(helper, FIRST), CAPACITY / 2 - 1))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertLevel(helper, 65_534, 15))
            .thenExecute(() -> fill(tank(helper, FIRST), 1))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertLevel(helper, 65_535, 15))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void changingTheChannelKeepsTheWater(GameTestHelper helper) {
        placeTank(helper, FIRST, 5 * BUCKET);
        helper.setBlock(FIRST.above(), ModBlocks.REDSTONE_OUTPUT.defaultBlockState()
            .setValue(SignalDeviceBlock.CHANNEL, DyeColor.RED));
        helper.useBlock(FIRST, playerWith(helper, GameType.SURVIVAL, Items.RED_DYE));
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                assertAmount(helper, FIRST, 5 * BUCKET);
                helper.assertBlockProperty(FIRST.above(), LevelDeviceBlock.POWER, 5);
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theTankSavesItsContent(GameTestHelper helper) {
        placeTank(helper, FIRST, 123_456);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        CompoundTag saved = tank(helper, FIRST).saveWithFullMetadata(registries);
        helper.assertValueEqual(saved.getString("id"), "signal_industries:fluid_tank", "saved id");
        helper.assertValueEqual(saved.getInt("version"), 1, "data version");
        helper.assertValueEqual(saved.getLong("amount"), 123_456L, "saved amount");
        assertLoadsAs(helper, saved, 123_456);

        saved.putLong("amount", Long.MAX_VALUE);
        assertLoadsAs(helper, saved, CAPACITY);
        saved.putLong("amount", -5);
        assertLoadsAs(helper, saved, 0);
        saved.putLong("amount", 500);
        saved.getCompound("variant").putString("fluid", "minecraft:lava");
        assertLoadsAs(helper, saved, 0);
        saved.remove("variant");
        assertLoadsAs(helper, saved, 0);
        helper.succeed();
    }

    /** A small change does not alter the block state, so only the tank itself can ask for saving. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void smallChangesAreSaved(GameTestHelper helper) {
        placeTank(helper, FIRST, 5 * BUCKET);
        BlockState before = helper.getBlockState(FIRST);
        LevelChunk chunk = helper.getLevel().getChunkAt(helper.absolutePos(FIRST));
        chunk.setUnsaved(false);
        fill(tank(helper, FIRST), 1);
        helper.assertValueEqual(helper.getBlockState(FIRST), before, "block state");
        helper.assertTrue(chunk.isUnsaved(), "the change would not be saved");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void commandsThatChangeTheWaterChangeTheSignal(GameTestHelper helper) {
        placeTank(helper, FIRST, 0);
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                HolderLookup.Provider registries = helper.getLevel().registryAccess();
                CompoundTag data = tank(helper, FIRST).saveWithFullMetadata(registries);
                data.putLong("amount", CAPACITY);
                data.getCompound("variant").putString("fluid", "minecraft:water");
                // What "/data merge block" does.
                tank(helper, FIRST).loadWithComponents(data, registries);
            })
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> assertLevel(helper, 65_535, 15))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theFlowFollowsTheSignal(GameTestHelper helper) {
        placePump(helper, 10 * BUCKET, 0);
        control(helper, 15);
        long[] start = new long[2];
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> remember(helper, start))
            .thenExecuteFor(20, () -> assertTotal(helper, 10 * BUCKET))
            .thenExecute(() -> assertFlowSince(helper, start, 4050))
            .thenExecute(() -> control(helper, 5))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> remember(helper, start))
            .thenIdle(20)
            .thenExecute(() -> assertFlowSince(helper, start, 1350))
            .thenExecute(() -> control(helper, 0))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> remember(helper, start))
            .thenIdle(20)
            .thenExecute(() -> {
                assertFlowSince(helper, start, 0);
                helper.assertBlockProperty(PUMP, WaterPumpBlock.RUNNING, false);
                assertTotal(helper, 10 * BUCKET);
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void thePumpStopsAtAFullTankWithoutLosingWater(GameTestHelper helper) {
        placePump(helper, BUCKET, CAPACITY - 5000);
        control(helper, 15);
        helper.startSequence()
            .thenIdle(20)
            .thenExecute(() -> {
                assertAmount(helper, FIRST, BUCKET - 5000);
                assertAmount(helper, SECOND, CAPACITY);
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void thePumpEmptiesATankCompletely(GameTestHelper helper) {
        placePump(helper, 5000, 0);
        control(helper, 15);
        helper.startSequence()
            .thenIdle(20)
            .thenExecute(() -> {
                assertAmount(helper, FIRST, 0);
                assertAmount(helper, SECOND, 5000);
                assertSignal(helper, FIRST, 0);
            })
            // It must notice new water without a new signal.
            .thenExecute(() -> fill(tank(helper, FIRST), 700))
            .thenIdle(2)
            .thenExecute(() -> assertAmount(helper, SECOND, 5700))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void anAdjacentTankDoesNotControlThePump(GameTestHelper helper) {
        placePump(helper, 10 * BUCKET, BUCKET);
        helper.startSequence()
            .thenIdle(20)
            .thenExecute(() -> {
                helper.assertBlockProperty(PUMP, WaterPumpBlock.RUNNING, false);
                assertAmount(helper, FIRST, 10 * BUCKET);
            })
            // With a cable it does, because then it is on purpose.
            .thenExecute(() -> {
                helper.setBlock(FIRST.above(), ModBlocks.SIGNAL_CABLE);
                helper.setBlock(PUMP.above(), ModBlocks.SIGNAL_CABLE);
            })
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> {
                helper.assertBlockProperty(PUMP, WaterPumpBlock.RUNNING, true);
                helper.assertTrue(tank(helper, FIRST).storage().getAmount() < 10 * BUCKET, "no water moved");
            })
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void cablesConnectOnlyToTheSidesOfThePump(GameTestHelper helper) {
        for (Direction side : Direction.values()) {
            helper.setBlock(PUMP.relative(side), ModBlocks.SIGNAL_CABLE);
        }
        helper.setBlock(PUMP, pump(Direction.EAST));
        assertPumpConnections(helper, Direction.Axis.X);
        helper.setBlock(PUMP, pump(Direction.UP));
        assertPumpConnections(helper, Direction.Axis.Y);
        helper.succeed();
    }

    /** Turning the pump moves its ports, so the signal has to find the new ones. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void turningThePumpMovesItsPorts(GameTestHelper helper) {
        helper.setBlock(PUMP, pump(Direction.EAST));
        control(helper, 15);
        helper.startSequence()
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> helper.assertBlockProperty(PUMP, WaterPumpBlock.RUNNING, true))
            .thenExecute(() -> helper.setBlock(PUMP, pump(Direction.UP)))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> helper.assertBlockProperty(PUMP, WaterPumpBlock.RUNNING, false))
            .thenExecute(() -> helper.setBlock(PUMP, pump(Direction.WEST)))
            .thenIdle(SETTLE_TICKS)
            .thenExecute(() -> helper.assertBlockProperty(PUMP, WaterPumpBlock.RUNNING, true))
            .thenSucceed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void waterFlowsWhereThePlayerLooks(GameTestHelper helper) {
        helper.setBlock(PUMP.below(), Blocks.STONE);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.setYHeadRot(Direction.EAST.toYRot());
        helper.placeAt(player, new ItemStack(ModBlocks.WATER_PUMP), PUMP.below(), Direction.UP);
        helper.assertBlockProperty(PUMP, WaterPumpBlock.FACING, Direction.EAST);
        helper.assertValueEqual(pump(Direction.EAST).rotate(Rotation.CLOCKWISE_90), pump(Direction.SOUTH), "rotated pump");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = TestWorld.LOADING_TIMEOUT)
    public void pumpingContinuesAfterReloadingTheChunk(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = remoteChunk(helper, 5000);
        BlockPos first = chunk.getBlockAt(6, 200, 8);
        BlockPos second = first.east(2);
        long total = 12 * BUCKET;

        level.setChunkForced(chunk.x, chunk.z, true);
        level.setBlockAndUpdate(first, ModBlocks.FLUID_TANK.defaultBlockState());
        level.setBlockAndUpdate(second, ModBlocks.FLUID_TANK.defaultBlockState());
        fill((FluidTankBlockEntity) level.getBlockEntity(first), total);
        level.setBlockAndUpdate(first.east(), pump(Direction.EAST));
        level.setBlockAndUpdate(first.east().above(), device(ModBlocks.SIGNAL_TEST_BLOCK, 15, DyeColor.WHITE));
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertTrue(remoteAmount(helper, second) > BUCKET, "waiting for the pump"))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, false))
            .thenWaitUntil(() -> assertLoaded(helper, first, false))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, true))
            .thenWaitUntil(() -> assertLoaded(helper, first, true))
            .thenExecute(() -> {
                helper.assertValueEqual(remoteAmount(helper, first) + remoteAmount(helper, second), total, "total");
                helper.assertTrue(remoteAmount(helper, first) > 0, "the test took too long to unload the chunk");
            })
            .thenWaitUntil(() -> helper.assertValueEqual(remoteAmount(helper, second), total, "pumped water"))
            .thenExecute(() -> level.setChunkForced(chunk.x, chunk.z, false))
            .thenSucceed();
    }

    private static void placePump(GameTestHelper helper, long first, long second) {
        placeTank(helper, FIRST, first);
        placeTank(helper, SECOND, second);
        helper.setBlock(PUMP, pump(Direction.EAST));
    }

    private static BlockState pump(Direction facing) {
        return ModBlocks.WATER_PUMP.defaultBlockState().setValue(WaterPumpBlock.FACING, facing);
    }

    private static void control(GameTestHelper helper, int power) {
        helper.setBlock(CONTROL, device(ModBlocks.SIGNAL_TEST_BLOCK, power, DyeColor.WHITE));
    }

    private static void placeTank(GameTestHelper helper, BlockPos pos, long amount) {
        helper.setBlock(pos, ModBlocks.FLUID_TANK);
        fill(tank(helper, pos), amount);
    }

    private static void fill(FluidTankBlockEntity tank, long amount) {
        try (Transaction transaction = Transaction.openOuter()) {
            if (tank.storage().insert(FluidVariant.of(Fluids.WATER), amount, transaction) != amount) {
                throw new IllegalStateException("The tank cannot hold " + amount + " more");
            }
            transaction.commit();
        }
    }

    private static FluidTankBlockEntity tank(GameTestHelper helper, BlockPos pos) {
        return helper.getBlockEntity(pos);
    }

    private static Player playerWith(GameTestHelper helper, GameType mode, Item item) {
        Player player = helper.makeMockPlayer(mode);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        return player;
    }

    /** The click must be used up, or the client would pour the bucket out next to the tank. */
    private static void assertBucketIsKept(GameTestHelper helper, Item bucket, long amount) {
        Player player = playerWith(helper, GameType.SURVIVAL, bucket);
        BlockPos pos = helper.absolutePos(FIRST);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        helper.assertTrue(helper.getBlockState(FIRST).useItemOn(player.getMainHandItem(), helper.getLevel(), player,
            InteractionHand.MAIN_HAND, hit).consumesAction(), "the click was not used up");
        helper.assertTrue(player.getMainHandItem().is(bucket), "the bucket changed");
        assertAmount(helper, FIRST, amount);
    }

    private static void assertLoadsAs(GameTestHelper helper, CompoundTag saved, long expected) {
        FluidTankBlockEntity loaded = (FluidTankBlockEntity) BlockEntity.loadStatic(
            helper.absolutePos(FIRST), helper.getBlockState(FIRST), saved, helper.getLevel().registryAccess());
        helper.assertValueEqual(loaded.storage().getAmount(), expected, "loaded amount");
        helper.assertValueEqual(loaded.storage().isResourceBlank(), expected == 0, "loaded as empty");
    }

    private static void assertAmount(GameTestHelper helper, BlockPos pos, long expected) {
        helper.assertValueEqual(tank(helper, pos).storage().getAmount(), expected, "droplets at " + pos);
    }

    private static void assertLevel(GameTestHelper helper, int signal, int display) {
        assertSignal(helper, FIRST, signal);
        helper.assertBlockProperty(FIRST, LevelDeviceBlock.POWER, display);
    }

    private static void assertTotal(GameTestHelper helper, long expected) {
        helper.assertValueEqual(tank(helper, FIRST).storage().getAmount() + tank(helper, SECOND).storage().getAmount(),
            expected, "total amount");
    }

    private static void remember(GameTestHelper helper, long[] start) {
        start[0] = helper.getTick();
        start[1] = tank(helper, SECOND).storage().getAmount();
    }

    private static void assertFlowSince(GameTestHelper helper, long[] start, long dropletsPerTick) {
        helper.assertValueEqual(tank(helper, SECOND).storage().getAmount() - start[1],
            (helper.getTick() - start[0]) * dropletsPerTick, "droplets moved");
    }

    private static void assertPumpConnections(GameTestHelper helper, Direction.Axis closed) {
        for (Direction side : Direction.values()) {
            helper.assertBlockProperty(PUMP.relative(side),
                SignalCableBlock.PROPERTY_BY_DIRECTION.get(side.getOpposite()), side.getAxis() != closed);
        }
    }

    private static long remoteAmount(GameTestHelper helper, BlockPos pos) {
        assertLoaded(helper, pos, true);
        return ((FluidTankBlockEntity) helper.getLevel().getBlockEntity(pos)).storage().getAmount();
    }
}
