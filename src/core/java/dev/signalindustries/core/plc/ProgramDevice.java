package dev.signalindustries.core.plc;

import dev.signalindustries.core.network.DeviceLogic;
import dev.signalindustries.core.network.PortSpec;
import dev.signalindustries.core.network.SignalDevice;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.network.SignalNode;
import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs a program in a signal engine. It scans once per step, but sleeps while another scan would
 * change nothing.
 *
 * <p>On each of its cables there is a port for every input and output of the program. An input is the
 * strongest signal of all cables, and an output goes to all of them. The cables stay separate networks.
 */
public final class ProgramDevice implements DeviceLogic {
    /**
     * How many steps a new program waits before its first scan. Until the first signals arrive, all
     * inputs are 0, and a program that divides by one of them would stop at once. When a world loads,
     * the neighbouring chunks may also come a few ticks later. Has to be shorter than the time for which
     * a redstone output keeps its power after loading.
     */
    public static final int START_DELAY = 10;

    /**
     * Makes a unit of {@link #work} take about as long as the other units of the engine. Measured, see
     * docs/benchmarks/signal-engine.md.
     */
    private static final int PROGRAM_SIZE_PER_UNIT = 8;

    private final SignalEngine engine;
    private final ProgramRun run;
    private final Runnable onFault;
    private final int cables;
    private final int inputs;
    private final int outputs;
    private final SignalDevice device;
    private int stepsUntilStart = START_DELAY;

    /**
     * @param region of the device, see {@link SignalEngine#addCable(long)}
     * @param onFault called during a step, so it must not change the engine
     */
    public ProgramDevice(SignalEngine engine, long region, List<SignalNode> cables, Program program, Runnable onFault) {
        this.engine = engine;
        this.run = program.start();
        this.onFault = onFault;
        this.cables = cables.size();
        this.inputs = program.inputs().size();
        this.outputs = program.outputs().size();
        List<PortSpec> ports = new ArrayList<>();
        for (int cable = 0; cable < this.cables; cable++) {
            program.inputs().forEach(input -> ports.add(PortSpec.input(input.channel())));
            program.outputs().forEach(output -> ports.add(PortSpec.output(output.channel())));
        }
        device = engine.addDevice(region, this, ports.toArray(PortSpec[]::new));
        for (int port = 0; port < ports.size(); port++) {
            engine.connect(device.port(port), cables.get(port / (inputs + outputs)));
        }
    }

    /** The program with its current values. */
    public ProgramRun run() {
        return run;
    }

    /** Stops the program. The cables stay. */
    public void remove() {
        engine.removeDevice(device);
    }

    private int port(int cable, int connection) {
        return cable * (inputs + outputs) + connection;
    }

    @Override
    public void evaluate(Ports ports) {
        if (run.fault().isPresent()) {
            return;
        }
        if (stepsUntilStart > 0) {
            stepsUntilStart--;
            engine.wake(device);
            return;
        }
        run.scan(input -> {
            AnalogSignal strongest = AnalogSignal.ZERO;
            for (int cable = 0; cable < cables; cable++) {
                strongest = strongest.max(ports.read(port(cable, input)));
            }
            return strongest;
        });
        for (int output = 0; output < outputs; output++) {
            for (int cable = 0; cable < cables; cable++) {
                ports.write(port(cable, inputs + output), run.output(output));
            }
        }
        if (run.fault().isPresent()) {
            onFault.run();
        } else if (!run.isSettled()) {
            engine.wake(device);
        }
    }

    @Override
    public int work() {
        return run.program().size() / PROGRAM_SIZE_PER_UNIT;
    }
}
