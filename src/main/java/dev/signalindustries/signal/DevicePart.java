package dev.signalindustries.signal;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.core.network.DeviceLogic;
import dev.signalindustries.core.network.PortSpec;
import dev.signalindustries.core.network.SignalDevice;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.network.SignalNode;
import dev.signalindustries.core.scada.Status;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.core.signal.LossReaction;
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
    private LossReaction lossReaction = LossReaction.OFF;
    private boolean failed;

    protected DevicePart(SignalEngine engine, BlockPos pos, PortSpec port) {
        this.engine = engine;
        DeviceLogic logic = new DeviceLogic() {
            @Override
            public void evaluate(Ports ports) {
                DevicePart.this.evaluate(ports);
            }

            @Override
            public void failed(RuntimeException error) {
                failed = true;
                SignalIndustries.LOGGER.error("The signal device at {} has failed and is switched off", pos, error);
            }
        };
        this.device = engine.addDevice(LevelSignals.region(pos), logic, Collections.nCopies(SIDES, port).toArray(PortSpec[]::new));
    }

    protected abstract void evaluate(DeviceLogic.Ports ports);

    /** The signal that the device would send or use without a manual one. Null if there is none. */
    @Nullable
    public abstract AnalogSignal automaticSignal();

    /** The signal that the device sends or uses. Null if there is none. */
    @Override
    @Nullable
    public final AnalogSignal signal() {
        return manualSignal == null ? automaticSignal() : manualSignal;
    }

    public final boolean isManual() {
        return manualSignal != null;
    }

    final void apply(DeviceSettings settings) {
        if (!Objects.equals(settings.manualSignal(), manualSignal) || settings.lossReaction() != lossReaction) {
            manualSignal = settings.manualSignal();
            lossReaction = settings.lossReaction();
            wake();
        }
    }

    protected final LossReaction lossReaction() {
        return lossReaction;
    }

    /** Whether the device has to go on without its signal. False with a manual one. */
    public boolean hasLostSignal() {
        return false;
    }

    /** What the device needs again after loading if its signal does not return, or null. */
    @Nullable
    protected AnalogSignal signalToSave() {
        return null;
    }

    @Override
    public final Status status() {
        return failed ? Status.FAILED : workingStatus();
    }

    protected abstract Status workingStatus();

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

    /** Null if there is no signal on any side. */
    @Nullable
    protected static AnalogSignal readStrongest(DeviceLogic.Ports ports) {
        AnalogSignal strongest = null;
        for (int port = 0; port < SIDES; port++) {
            if (ports.hasSignal(port)) {
                strongest = strongest == null ? ports.read(port) : strongest.max(ports.read(port));
            }
        }
        return strongest;
    }

    /** @param value null to send no signal */
    protected static void writeAll(DeviceLogic.Ports ports, @Nullable AnalogSignal value) {
        for (int port = 0; port < SIDES; port++) {
            if (value == null) {
                ports.stop(port);
            } else {
                ports.write(port, value);
            }
        }
    }
}
