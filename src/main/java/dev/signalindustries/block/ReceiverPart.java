package dev.signalindustries.block;

import dev.signalindustries.core.network.DeviceLogic;
import dev.signalindustries.core.network.PortSpec;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.scada.Status;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.signal.DevicePart;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Receives the strongest signal on the device's channel from all sides.
 *
 * <p>The engine must not change blocks, so each change only schedules a block tick. Vanilla runs
 * those only where the neighbouring chunks are loaded too.
 */
class ReceiverPart extends DevicePart {
    private final ServerLevel level;
    private final BlockPos pos;
    private final Block block;
    private final DyeColor channel;
    @Nullable
    private AnalogSignal received;

    ReceiverPart(SignalEngine engine, ServerLevel level, BlockPos pos, BlockState state) {
        super(engine, pos, PortSpec.input(state.getValue(SignalDeviceBlock.CHANNEL).getId()));
        this.level = level;
        this.pos = pos;
        this.block = state.getBlock();
        this.channel = state.getValue(SignalDeviceBlock.CHANNEL);
    }

    @Override
    public final BlockState type() {
        return block.defaultBlockState().setValue(SignalDeviceBlock.CHANNEL, channel);
    }

    /** False until the engine has evaluated the device for the first time. */
    @Override
    public final boolean isReady() {
        return received != null;
    }

    @Override
    public final AnalogSignal automaticSignal() {
        return received == null ? AnalogSignal.ZERO : received;
    }

    @Override
    public Status status() {
        return signal().equals(AnalogSignal.ZERO) ? Status.OFF : Status.ON;
    }

    @Override
    protected void evaluate(DeviceLogic.Ports ports) {
        received = readStrongest(ports);
        // Ignored if a tick is already pending. That tick then uses the newer signal.
        level.scheduleTick(pos, block, 1);
    }

    @Override
    public boolean update(BlockState state) {
        return state.is(block) && state.getValue(SignalDeviceBlock.CHANNEL) == channel;
    }
}
