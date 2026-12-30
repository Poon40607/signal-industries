package dev.signalindustries.block;

import com.mojang.serialization.MapCodec;
import dev.signalindustries.core.network.DeviceLogic;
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
import net.minecraft.world.level.chunk.LevelChunk;

/** Turns the signal on its channel into redstone power. Using it shows the exact signal. */
public final class RedstoneOutputBlock extends LevelDeviceBlock {
    public static final MapCodec<RedstoneOutputBlock> CODEC = simpleCodec(RedstoneOutputBlock::new);

    /**
     * How long the saved power is kept after loading while no signal arrives. The source may be in a
     * chunk that loads a little later, and without this delay every such machine would flicker.
     */
    private static final int LOAD_GRACE_TICKS = 20;

    public RedstoneOutputBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<RedstoneOutputBlock> codec() {
        return CODEC;
    }

    @Override
    protected Component use(BlockState state, ServerLevel level, BlockPos pos, Player player) {
        return describe(state, LevelSignals.of(level).part(pos) instanceof Receiver receiver
            ? receiver.signal() : AnalogSignal.ZERO);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!(LevelSignals.of(level).part(pos) instanceof Receiver receiver) || !receiver.isReady()) {
            return;
        }
        int power = receiver.signal().toRedstone();
        if (power == state.getValue(POWER)) {
            return;
        }
        if (receiver.graceTicks > 0) {
            receiver.graceTicks--;
            level.scheduleTick(pos, this, 1);
            return;
        }
        level.setBlock(pos, state.setValue(POWER, power), Block.UPDATE_ALL);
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
        return new Receiver(engine, level, pos, state);
    }

    private static final class Receiver extends ReceiverPart {
        /** Block ticks left to wait for the first signal. */
        private int graceTicks;

        Receiver(SignalEngine engine, ServerLevel level, BlockPos pos, BlockState state) {
            super(engine, level, pos, state);
        }

        @Override
        public void loadedFromChunk(LevelChunk chunk) {
            graceTicks = LOAD_GRACE_TICKS;
        }

        @Override
        protected void evaluate(DeviceLogic.Ports ports) {
            super.evaluate(ports);
            if (isManual() || !signal().equals(AnalogSignal.ZERO)) {
                graceTicks = 0;
            }
        }
    }
}
