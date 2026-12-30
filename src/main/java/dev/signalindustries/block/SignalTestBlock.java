package dev.signalindustries.block;

import com.mojang.serialization.MapCodec;
import dev.signalindustries.core.signal.AnalogSignal;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A hand-adjustable signal source. Using it steps the level up, sneak-using steps it down, and
 * both directions wrap around. The level is output as redstone power and to comparators.
 *
 * <p>The level lives in the block state, so vanilla saves and synchronizes it. That limits the
 * block to 16 steps; see docs/adr/0003-signal-test-block.md.
 */
public final class SignalTestBlock extends Block {
    public static final MapCodec<SignalTestBlock> CODEC = simpleCodec(SignalTestBlock::new);
    public static final IntegerProperty POWER = BlockStateProperties.POWER;

    public SignalTestBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(POWER, 0));
    }

    @Override
    protected MapCodec<SignalTestBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(POWER);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        // Adventure-mode players may not reconfigure machines, as with vanilla repeaters.
        if (!player.getAbilities().mayBuild) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide) {
            int step = player.isSecondaryUseActive() ? -1 : 1;
            int power = Math.floorMod(state.getValue(POWER) + step, AnalogSignal.MAX_REDSTONE + 1);
            level.setBlock(pos, state.setValue(POWER, power), Block.UPDATE_ALL);
            player.displayClientMessage(describe(power), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static Component describe(int power) {
        return Component.translatable("message.signal_industries.signal_test_block.level",
            AnalogSignal.fromRedstone(power).value(), AnalogSignal.MAX_VALUE, power);
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return state.getValue(POWER);
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return state.getValue(POWER);
    }
}
