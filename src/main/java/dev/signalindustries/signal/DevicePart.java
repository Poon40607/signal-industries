package dev.signalindustries.signal;

import dev.signalindustries.core.network.DeviceLogic;
import dev.signalindustries.core.network.PortSpec;
import dev.signalindustries.core.network.SignalDevice;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.network.SignalNode;
import dev.signalindustries.core.signal.AnalogSignal;
import java.util.Collections;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * A device with the same kind of port on each side. The ports are separate nodes, so a device
 * never joins the networks on its different sides.
 */
public abstract class DevicePart implements SignalPart {
    private static final int SIDES = Direction.values().length;

    private final SignalEngine engine;
    private final SignalDevice device;

    protected DevicePart(SignalEngine engine, BlockPos pos, PortSpec port) {
        this.engine = engine;
        this.device = engine.addDevice(LevelSignals.region(pos), this::evaluate, Collections.nCopies(SIDES, port).toArray(PortSpec[]::new));
    }

    protected abstract void evaluate(DeviceLogic.Ports ports);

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
