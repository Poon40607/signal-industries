package dev.signalindustries.signal;

import dev.signalindustries.core.network.DeviceLogic;
import dev.signalindustries.core.network.PortSpec;
import dev.signalindustries.core.network.SignalDevice;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.network.SignalNode;
import dev.signalindustries.core.signal.AnalogSignal;
import java.util.Collections;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.jetbrains.annotations.Nullable;

/**
 * A device with the same kind of port on each side. The ports are separate nodes, so a device
 * never joins the networks on its different sides.
 *
 * <p>Players can replace the signal of a device by a manual one, whether the device sends or receives it.
 * See docs/adr/0011-scada-terminal.md.
 */
public abstract class DevicePart implements ObservedPart {
    private static final int SIDES = Direction.values().length;

    private final SignalEngine engine;
    private final SignalDevice device;
    @Nullable
    private AnalogSignal manualSignal;

    protected DevicePart(SignalEngine engine, BlockPos pos, PortSpec port) {
        this.engine = engine;
        this.device = engine.addDevice(LevelSignals.region(pos), this::evaluate, Collections.nCopies(SIDES, port).toArray(PortSpec[]::new));
    }

    protected abstract void evaluate(DeviceLogic.Ports ports);

    /** The signal that the device would send, or that it receives, without a manual one. */
    public abstract AnalogSignal automaticSignal();

    /** The signal that the device sends or uses. */
    @Override
    public final AnalogSignal signal() {
        return manualSignal == null ? automaticSignal() : manualSignal;
    }

    public final boolean isManual() {
        return manualSignal != null;
    }

    /** Null returns to the automatic signal. */
    final void setManualSignal(@Nullable AnalogSignal signal) {
        if (!Objects.equals(signal, manualSignal)) {
            manualSignal = signal;
            wake();
        }
    }

    @Override
    public SignalNode node(Direction side) {
        return device.port(side.ordinal());
    }

    @Override
    public final void remove() {
        engine.removeDevice(device);
    }

    /** Requests an {@link #evaluate} call in the next step. */
    protected final void wake() {
        engine.wake(device);
    }

    protected static AnalogSignal readStrongest(DeviceLogic.Ports ports) {
        AnalogSignal strongest = AnalogSignal.ZERO;
        for (int port = 0; port < SIDES; port++) {
            strongest = strongest.max(ports.read(port));
        }
        return strongest;
    }

    protected static void writeAll(DeviceLogic.Ports ports, AnalogSignal value) {
        for (int port = 0; port < SIDES; port++) {
            ports.write(port, value);
        }
    }
}
