package dev.signalindustries.block;

import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.signal.LevelSignals;
import dev.signalindustries.signal.SignalPart;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Measures something and sends it as a signal. The measurement is repeated in block ticks, which
 * vanilla runs only where the neighbouring chunks are loaded, so sensors may look at the blocks
 * next to them.
 *
 * <p>The exact signal is not saved, because it can be measured again. Until the first measurement
 * after loading, the sensor sends the saved display level, which is close to it.
 */
public abstract class SensorBlock extends LevelDeviceBlock {
    /** Half a second. */
    public static final int SAMPLE_TICKS = 10;

    protected SensorBlock(Properties properties) {
        super(properties);
    }

    protected abstract AnalogSignal measure(ServerLevel level, BlockPos pos);

    /** False if the sensor notices every change, so that its last measurement is always right. */
    protected boolean measuresRegularly() {
        return true;
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        sample(state, level, pos);
        level.scheduleTick(pos, this, SAMPLE_TICKS);
    }

    /** The display and comparators keep showing the measurement when a player has set a manual signal. */
    protected final AnalogSignal sample(BlockState state, ServerLevel level, BlockPos pos) {
        AnalogSignal measurement = measure(level, pos);
        if (LevelSignals.of(level).part(pos) instanceof SourcePart part) {
            part.setSignal(measurement);
        }
        int power = measurement.toRedstone();
        if (power != state.getValue(POWER)) {
            level.setBlock(pos, state.setValue(POWER, power), Block.UPDATE_ALL);
        }
        return measurement;
    }

    @Override
    protected Component use(BlockState state, ServerLevel level, BlockPos pos, Player player) {
        AnalogSignal measurement = sample(state, level, pos);
        return describe(state, measurement, meaning(measurement));
    }

    /** Runs when the block is placed, gets another channel or is loaded, so it needs a measurement. */
    @Override
    public final SignalPart createPart(SignalEngine engine, ServerLevel level, BlockPos pos, BlockState state) {
        level.scheduleTick(pos, this, 1);
        AnalogSignal estimate = AnalogSignal.fromRedstone(state.getValue(POWER));
        return measuresRegularly() ? new SensorPart(engine, pos, state, estimate)
            : new SourcePart(engine, pos, state, estimate, false);
    }
}
