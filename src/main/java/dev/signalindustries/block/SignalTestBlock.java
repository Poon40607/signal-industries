package dev.signalindustries.block;

import com.mojang.serialization.MapCodec;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.signal.SignalPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A hand-adjustable signal source. Using it steps the level up, sneak-using steps it down, and
 * both directions wrap around. The level drives the block's channel on all sides and is also output
 * as redstone power and to comparators.
 *
 * <p>The level lives in the block state, so vanilla saves and synchronizes it. That limits the
 * block to 16 steps; see docs/adr/0003-signal-test-block.md.
 */
public final class SignalTestBlock extends LevelDeviceBlock {
    public static final MapCodec<SignalTestBlock> CODEC = simpleCodec(SignalTestBlock::new);

    public SignalTestBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<SignalTestBlock> codec() {
        return CODEC;
    }

    @Override
    protected Component use(BlockState state, ServerLevel level, BlockPos pos, Player player) {
        int step = player.isSecondaryUseActive() ? -1 : 1;
        int power = Math.floorMod(state.getValue(POWER) + step, AnalogSignal.MAX_REDSTONE + 1);
        level.setBlock(pos, state.setValue(POWER, power), Block.UPDATE_ALL);
        return describe(state, AnalogSignal.fromRedstone(power));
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
    public SignalPart createPart(SignalEngine engine, ServerLevel level, BlockPos pos, BlockState state) {
        return new SourcePart(engine, pos, state, AnalogSignal.fromRedstone(state.getValue(POWER)), true) {
            @Override
            public boolean update(BlockState newState) {
                if (!super.update(newState)) {
                    return false;
                }
                setSignal(AnalogSignal.fromRedstone(newState.getValue(POWER)));
                return true;
            }
        };
    }
}
