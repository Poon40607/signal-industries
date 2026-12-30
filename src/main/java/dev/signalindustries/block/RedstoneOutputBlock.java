package dev.signalindustries.block;

import com.mojang.serialization.MapCodec;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.signal.LevelSignals;
import dev.signalindustries.signal.SignalPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Turns the signal on its channel into redstone power. Using it shows the exact signal.
 *
 * <p>After loading, it keeps the saved power until a signal arrives. Without that, every such machine would
 * flicker if the source is in a chunk that loads a little later.
 */
public final class RedstoneOutputBlock extends LevelDeviceBlock {
    public static final MapCodec<RedstoneOutputBlock> CODEC = simpleCodec(RedstoneOutputBlock::new);

    public RedstoneOutputBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<RedstoneOutputBlock> codec() {
        return CODEC;
    }

    @Override
    public boolean isReceiver() {
        return true;
    }

    @Override
    protected Component use(BlockState state, ServerLevel level, BlockPos pos, Player player) {
        return describe(state, LevelSignals.of(level).part(pos) instanceof ReceiverPart receiver
            ? receiver.signal() : AnalogSignal.ZERO);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!(LevelSignals.of(level).part(pos) instanceof ReceiverPart receiver) || !receiver.isReady()) {
            return;
        }
        int power = receiver.signal().toRedstone();
        if (power != state.getValue(POWER)) {
            level.setBlock(pos, state.setValue(POWER, power), Block.UPDATE_ALL);
        }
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
        return new ReceiverPart(engine, level, pos, state);
    }
}
