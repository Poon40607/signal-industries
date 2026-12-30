package dev.signalindustries.block;

import dev.signalindustries.core.network.DeviceLogic;
import dev.signalindustries.core.network.PortSpec;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.signal.DevicePart;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Drives the device's channel on all sides with one value. */
class SourcePart extends DevicePart {
    private final Block block;
    private final DyeColor channel;
    private AnalogSignal signal;

    SourcePart(SignalEngine engine, BlockPos pos, BlockState state, AnalogSignal signal) {
        super(engine, pos, PortSpec.output(state.getValue(SignalDeviceBlock.CHANNEL).getId()));
        this.block = state.getBlock();
        this.channel = state.getValue(SignalDeviceBlock.CHANNEL);
        this.signal = signal;
    }

    final AnalogSignal signal() {
        return signal;
    }

    final void setSignal(AnalogSignal signal) {
        if (!signal.equals(this.signal)) {
            this.signal = signal;
            wake();
        }
    }

    @Override
    protected final void evaluate(DeviceLogic.Ports ports) {
        writeAll(ports, signal);
    }

    @Override
    public boolean update(BlockState state) {
        return state.is(block) && state.getValue(SignalDeviceBlock.CHANNEL) == channel;
    }
}
