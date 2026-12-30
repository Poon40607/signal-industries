package dev.signalindustries.core.plc;

import dev.signalindustries.core.network.DeviceLogic;
import dev.signalindustries.core.network.PortSpec;
import dev.signalindustries.core.network.SignalDevice;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.network.SignalNode;
import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Runs a program in a signal engine. It scans once per step, but sleeps while another scan would
 * change nothing. While the program is paused or stopped, it sends no signals.
 *
 * <p>On each of its cables there is a port for every input and output of the program. An input is the
 * strongest signal of all cables, and an output goes to all of them. The cables stay separate networks.
 */
public final class ProgramDevice implements DeviceLogic {
    /**
     * Makes a unit of {@link #work} take about as long as the other units of the engine. Measured, see
     * docs/benchmarks/signal-engine.md.
     */
    private static final int PROGRAM_SIZE_PER_UNIT = 8;

    private final SignalEngine engine;
    private final ProgramRun run;
    private final Consumer<RuntimeException> onMistake;
    private final Runnable onChange;
    private final int cables;
    private final int inputs;
    private final int outputs;
    private final SignalDevice device;
    private boolean sending = true;

    /**
     * @param region of the device, see {@link SignalEngine#addCable(long)}
     * @param run what {@link Program#start} or {@link Program#resume} returns
     * @param onChange called when the program pauses, continues or stops. This happens during a step, so it must
     *     not change the engine.
     * @param onMistake see {@link DeviceLogic#failed}
     */
    public ProgramDevice(SignalEngine engine, long region, List<SignalNode> cables, ProgramRun run, Runnable onChange,
                         Consumer<RuntimeException> onMistake) {
        this.engine = engine;
        this.run = run;
        this.onChange = onChange;
        this.onMistake = onMistake;
        Program program = run.program();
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
        run.scan(input -> strongest(ports, input));
        for (int output = 0; output < outputs; output++) {
            for (int cable = 0; cable < cables; cable++) {
                int port = port(cable, inputs + output);
                // Also while the program waits for its first signals. Otherwise two controllers that send
                // signals to each other would wait forever.
                if (run.isSending()) {
                    ports.write(port, run.output(output));
                } else {
                    ports.stop(port);
                }
            }
        }
        if (run.isSending() != sending) {
            sending = run.isSending();
            onChange.run();
        }
        if (!run.isSettled()) {
            engine.wake(device);
        }
    }

    /** Null if there is no signal on any cable. */
    private AnalogSignal strongest(Ports ports, int input) {
        AnalogSignal strongest = null;
        for (int cable = 0; cable < cables; cable++) {
            int port = port(cable, input);
            if (ports.hasSignal(port)) {
                strongest = strongest == null ? ports.read(port) : strongest.max(ports.read(port));
            }
        }
        return strongest;
    }

    @Override
    public void failed(RuntimeException error) {
        onMistake.accept(error);
    }

    @Override
    public int work() {
        return run.program().size() / PROGRAM_SIZE_PER_UNIT;
    }
}
