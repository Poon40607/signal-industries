package dev.signalindustries.gametest;

import dev.signalindustries.block.SignalTestBlock;
import dev.signalindustries.registry.ModBlocks;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;

/** Runs the signal test block inside a real dedicated-server world. */
public final class SignalTestBlockGameTest implements FabricGameTest {
    private static final BlockPos SOURCE = new BlockPos(3, 2, 3);
    private static final BlockPos OUTPUT = SOURCE.east();

    @GameTest(template = EMPTY_STRUCTURE)
    public void isPlacedWithNoSignal(GameTestHelper helper) {
        helper.setBlock(SOURCE, ModBlocks.SIGNAL_TEST_BLOCK);
        assertPower(helper, 0);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void useStepsThroughEveryLevelAndWraps(GameTestHelper helper) {
        placeSource(helper, 0);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        for (int expected = 1; expected <= 15; expected++) {
            helper.useBlock(SOURCE, player);
            assertPower(helper, expected);
        }
        helper.useBlock(SOURCE, player);
        assertPower(helper, 0);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void sneakUseStepsDownAndWraps(GameTestHelper helper) {
        placeSource(helper, 1);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.setShiftKeyDown(true);
        helper.useBlock(SOURCE, player);
        assertPower(helper, 0);
        helper.useBlock(SOURCE, player);
        assertPower(helper, 15);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void playersWithoutBuildPermissionCannotChangeIt(GameTestHelper helper) {
        placeSource(helper, 5);
        Player player = helper.makeMockPlayer(GameType.ADVENTURE);
        player.getAbilities().mayBuild = false;
        helper.useBlock(SOURCE, player);
        assertPower(helper, 5);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void powersAdjacentRedstoneAndFollowsChanges(GameTestHelper helper) {
        placeWire(helper);
        placeSource(helper, 14);
        assertWire(helper, 14);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        helper.useBlock(SOURCE, player);
        assertWire(helper, 15);
        helper.useBlock(SOURCE, player);
        assertWire(helper, 0);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void removingItRemovesThePower(GameTestHelper helper) {
        placeWire(helper);
        placeSource(helper, 15);
        assertWire(helper, 15);
        helper.destroyBlock(SOURCE);
        assertWire(helper, 0);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void comparatorReadsTheLevel(GameTestHelper helper) {
        placeSource(helper, 8);
        helper.setBlock(OUTPUT.below(), Blocks.STONE);
        helper.setBlock(OUTPUT, Blocks.COMPARATOR.defaultBlockState()
            .setValue(ComparatorBlock.FACING, Direction.WEST));
        helper.useBlock(SOURCE, helper.makeMockPlayer(GameType.SURVIVAL));
        helper.succeedWhen(() -> {
            ComparatorBlockEntity comparator = helper.getBlockEntity(OUTPUT);
            helper.assertValueEqual(comparator.getOutputSignal(), 9, "comparator output");
        });
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void doesNotRelayPowerFromNeighbours(GameTestHelper helper) {
        placeSource(helper, 0);
        helper.setBlock(SOURCE.west(), Blocks.LEVER.defaultBlockState()
            .setValue(LeverBlock.FACE, AttachFace.WALL)
            .setValue(LeverBlock.FACING, Direction.WEST)
            .setValue(LeverBlock.POWERED, true));
        // The wire must come last: it samples its neighbours when placed, and nothing would
        // tell it about a lever added two blocks away afterwards.
        placeWire(helper);
        assertWire(helper, 0);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void isPickaxeMineableAndDropsItself(GameTestHelper helper) {
        placeSource(helper, 3);
        helper.assertTrue(helper.getBlockState(SOURCE).is(BlockTags.MINEABLE_WITH_PICKAXE),
            "expected the block to be in minecraft:mineable/pickaxe");
        helper.getLevel().destroyBlock(helper.absolutePos(SOURCE), true);
        helper.assertItemEntityPresent(ModBlocks.SIGNAL_TEST_BLOCK.asItem(), SOURCE, 2.0);
        helper.succeed();
    }

    /** Pins the saved form: changing the id or the property name would break existing worlds. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void savedStateFormatIsStable(GameTestHelper helper) {
        BlockState state = ModBlocks.SIGNAL_TEST_BLOCK.defaultBlockState().setValue(SignalTestBlock.POWER, 7);
        CompoundTag saved = NbtUtils.writeBlockState(state);
        helper.assertValueEqual(saved.getString("Name"), "signal_industries:signal_test_block", "saved id");
        helper.assertValueEqual(saved.getCompound("Properties").getString("power"), "7", "saved power");
        helper.assertValueEqual(
            NbtUtils.readBlockState(helper.getLevel().holderLookup(Registries.BLOCK), saved), state, "loaded state");
        helper.succeed();
    }

    private static void placeSource(GameTestHelper helper, int power) {
        helper.setBlock(SOURCE, ModBlocks.SIGNAL_TEST_BLOCK.defaultBlockState().setValue(SignalTestBlock.POWER, power));
    }

    private static void placeWire(GameTestHelper helper) {
        helper.setBlock(OUTPUT.below(), Blocks.STONE);
        helper.setBlock(OUTPUT, Blocks.REDSTONE_WIRE);
    }

    private static void assertPower(GameTestHelper helper, int expected) {
        helper.assertBlockProperty(SOURCE, SignalTestBlock.POWER, expected);
    }

    private static void assertWire(GameTestHelper helper, int expected) {
        helper.assertBlockProperty(OUTPUT, RedStoneWireBlock.POWER, expected);
    }
}
