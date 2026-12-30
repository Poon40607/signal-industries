package dev.signalindustries.core.plc;

import dev.signalindustries.core.signal.AnalogSignal;
import java.util.Arrays;
import java.util.Optional;
import java.util.function.IntFunction;

/**
 * A program that is running in one controller, with its variables, timers and counters.
 *
 * <p>A scan reads all inputs, runs the program from top to bottom, and then has new outputs. It
 * depends only on the inputs and on what the previous scan left behind, never on real time.
 */
public final class ProgramRun {
    static final int TIMER_OFF = -1;

    private final Program program;

    /** Inputs, outputs, number variables and counts. */
    final double[] numbers;
    /** Switch variables and the results of timers. */
    final boolean[] switches;
    /** How many scans ago each condition turned on, up to the duration, or {@link #TIMER_OFF}. */
    final int[] timers;
    /** Whether the condition of each counter was on in the last scan. */
    final boolean[] counters;

    private final double[] numbersBefore;
    private final boolean[] switchesBefore;
    private final int[] timersBefore;

    private boolean settled;
    private ProgramError fault;

    ProgramRun(Program program) {
        this.program = program;
        this.numbers = program.numbers.clone();
        this.switches = program.switches.clone();
        this.timers = new int[program.timers];
        Arrays.fill(timers, TIMER_OFF);
        this.counters = new boolean[program.counters];
        this.numbersBefore = new double[numbers.length];
        this.switchesBefore = new boolean[switches.length];
        this.timersBefore = new int[timers.length];
    }

    public Program program() {
        return program;
    }

    /**
     * Runs the program once. After a fault this does nothing.
     *
     * @param inputs gives the signal for an index in {@link Program#inputs}
     */
    public void scan(IntFunction<AnalogSignal> inputs) {
        if (fault != null) {
            return;
        }
        for (int i = 0; i < program.inputs().size(); i++) {
            numbers[program.inputs().get(i).slot()] = inputs.apply(i).value();
        }
        System.arraycopy(numbers, 0, numbersBefore, 0, numbers.length);
        System.arraycopy(switches, 0, switchesBefore, 0, switches.length);
        System.arraycopy(timers, 0, timersBefore, 0, timers.length);
        try {
            Statement.runAll(program.statements, this);
            // The counters are left out: if only they have changed, they do not change again.
            settled = Arrays.equals(numbers, numbersBefore) && Arrays.equals(switches, switchesBefore)
                && Arrays.equals(timers, timersBefore);
        } catch (Expression.Fault e) {
            fault = e.error;
            settled = true;
            program.outputs().forEach(output -> numbers[output.slot()] = 0);
        }
    }

    /**
     * Whether another scan with the same inputs would change nothing. The controller can then wait for
     * an input to change.
     */
    public boolean isSettled() {
        return settled;
    }

    /** What stopped the program, if it has stopped. All outputs are 0 then. */
    public Optional<ProgramError> fault() {
        return Optional.ofNullable(fault);
    }

    /** The last signal that was read. */
    public AnalogSignal input(int index) {
        return signal(program.inputs().get(index));
    }

    public AnalogSignal output(int index) {
        return signal(program.outputs().get(index));
    }

    private AnalogSignal signal(Program.Connection connection) {
        return new AnalogSignal((int) numbers[connection.slot()]);
    }
}
