package dev.signalindustries.block;

import dev.signalindustries.core.network.DeviceLogic;
import dev.signalindustries.core.network.PortSpec;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.scada.Status;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.core.signal.LossReaction;
import dev.signalindustries.core.signal.ReceivedSignal;
import dev.signalindustries.signal.DevicePart;
import dev.signalindustries.signal.LevelSignals;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

/**
 * Receives the strongest signal on the device's channel from all sides. Without a signal, the machine does
 * what players have set for this case.
 *
 * <p>The engine must not change blocks, so each change only schedules a block tick. Vanilla runs
 * those only where the neighbouring chunks are loaded too.
 */
class ReceiverPart extends DevicePart {
    private final ServerLevel level;
    private final BlockPos pos;
    private final Block block;
    private final DyeColor channel;
    private ReceivedSignal received = new ReceivedSignal();
    /** The signal for which the last block tick was requested. Null before the first one. */
    @Nullable
    private AnalogSignal announced;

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

    @Override
    public void loadedFromChunk(LevelChunk chunk) {
        received = ReceivedSignal.afterLoading(LevelSignals.of(level).lastSignal(pos));
    }

    /** False until the first signal arrives or is lost. The machine stays as it was saved until then. */
    @Override
    public final boolean isReady() {
        return announced != null;
    }

    @Override
    public final AnalogSignal automaticSignal() {
        return received.isLost() ? lossReaction().react(received.lastValue()) : received.lastValue();
    }

    @Override
    public final boolean hasLostSignal() {
        return received.isLost() && !isManual();
    }

    @Override
    @Nullable
    protected final AnalogSignal signalToSave() {
        return lossReaction() == LossReaction.KEEP ? received.lastValue() : null;
    }

    @Override
    protected final Status workingStatus() {
        return hasLostSignal() ? Status.NO_SIGNAL : machineStatus();
    }

    /** What the machine does with its signal. */
    protected Status machineStatus() {
        return signal().equals(AnalogSignal.ZERO) ? Status.OFF : Status.ON;
    }

    @Override
    protected final void evaluate(DeviceLogic.Ports ports) {
        if (received.update(readStrongest(ports))) {
            wake();
        }
        if ((!received.isExpected() || isManual()) && !signal().equals(announced)) {
            announced = signal();
            // Ignored if a tick is already pending. That tick then uses the newer signal.
            level.scheduleTick(pos, block, 1);
        }
    }

    @Override
    public boolean update(BlockState state) {
        return state.is(block) && state.getValue(SignalDeviceBlock.CHANNEL) == channel;
    }
}
