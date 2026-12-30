package dev.signalindustries.block;

import dev.signalindustries.core.network.DeviceLogic;
import dev.signalindustries.core.network.PortSpec;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.scada.Status;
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
    private boolean ready;

    /** @param ready false if this signal is only an estimate until the first {@link #setSignal} */
    SourcePart(SignalEngine engine, BlockPos pos, BlockState state, AnalogSignal signal, boolean ready) {
        super(engine, pos, PortSpec.output(state.getValue(SignalDeviceBlock.CHANNEL).getId()));
        this.block = state.getBlock();
        this.channel = state.getValue(SignalDeviceBlock.CHANNEL);
        this.signal = signal;
        this.ready = ready;
    }

    @Override
    public final BlockState type() {
        return block.defaultBlockState().setValue(SignalDeviceBlock.CHANNEL, channel);
    }

    @Override
    public final AnalogSignal automaticSignal() {
        return signal;
    }

    @Override
    public final boolean isReady() {
        return ready;
    }

    @Override
    public final Status status() {
        return Status.NORMAL;
    }

    final void setSignal(AnalogSignal signal) {
        ready = true;
        if (!signal.equals(this.signal)) {
            this.signal = signal;
            wake();
        }
    }

    @Override
    protected final void evaluate(DeviceLogic.Ports ports) {
        writeAll(ports, signal());
    }

    @Override
    public boolean update(BlockState state) {
        return state.is(block) && state.getValue(SignalDeviceBlock.CHANNEL) == channel;
    }
}
