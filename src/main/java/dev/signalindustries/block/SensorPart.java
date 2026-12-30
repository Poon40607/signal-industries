package dev.signalindustries.block;

import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.signal.TimedPart;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Sends measurements that a block repeats. Minecraft keeps chunks in memory in which no block runs. A sensor
 * there would send its last measurement forever, so its signal ends.
 */
final class SensorPart extends SourcePart implements TimedPart {
    /** Since the last check. The estimate counts too, because block ticks start some time after loading. */
    private boolean measured = true;

    SensorPart(SignalEngine engine, BlockPos pos, BlockState state, AnalogSignal estimate) {
        super(engine, pos, state, estimate, false);
    }

    @Override
    void setSignal(AnalogSignal signal) {
        measured = true;
        super.setSignal(signal);
    }

    @Override
    public void checkTimeout() {
        if (!measured) {
            stopSignal();
        }
        measured = false;
    }
}
