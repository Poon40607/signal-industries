package dev.signalindustries.core.plc;

import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.core.signal.ReceivedSignal;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntFunction;

/**
 * A program that is running in one controller, with its variables, timers and counters.
 *
 * <p>A scan reads all inputs, runs the program from top to bottom, and then has new outputs. It
 * depends only on the inputs and on what the previous scan left behind, never on real time.
 *
 * <p>The program starts when all inputs have a signal. It pauses when an input loses it, unless the program
 * checks that input with "missing". See docs/adr/0012-lost-signals.md.
 */
public final class ProgramRun {
    static final int TIMER_OFF = -1;

    private final Program program;

    /** One for each input. */
    final ReceivedSignal[] received;

    /** Inputs, outputs, number variables, counts, and the results of filters and PID controllers. */
    final double[] numbers;
    /** Switch variables and the results of timers. */
    final boolean[] switches;
    /** How many scans ago each condition turned on, up to the duration, or {@link #TIMER_OFF}. */
    final int[] timers;
    /** Whether the condition of each counter was on in the last scan. */
    final boolean[] counters;
    /** The integral part of each PID controller, in units of its result. */
    final double[] integrals;
    /** The last value that each PID controller with a derivative part has seen. Not a number before that. */
    final double[] lastValues;
    /** How many scans each PID controller waits until it calculates again. 0 if it is at rest. */
    final int[] waits;

    private final double[] numbersBefore;
    private final boolean[] switchesBefore;
    private final int[] timersBefore;

    private boolean settled;
    private ProgramError fault;

    ProgramRun(Program program) {
        this.program = program;
        this.received = new ReceivedSignal[program.inputs().size()];
        Arrays.setAll(received, input -> new ReceivedSignal());
        this.numbers = program.numbers.clone();
        this.switches = program.switches.clone();
        this.timers = new int[program.timers.size()];
        Arrays.fill(timers, TIMER_OFF);
        this.counters = new boolean[program.counters.size()];
        this.integrals = new double[program.pids.size()];
        this.lastValues = new double[program.pids.size()];
        Arrays.fill(lastValues, Double.NaN);
        this.waits = new int[program.pids.size()];
        this.numbersBefore = new double[numbers.length];
        this.switchesBefore = new boolean[switches.length];
        this.timersBefore = new int[timers.length];
    }

    public Program program() {
        return program;
    }

    /**
     * Runs the program once, unless it is paused or still waits for its first signals. After a fault this
     * does nothing.
     *
     * @param inputs gives the signal for an index in {@link Program#inputs}, or null if there is none
     */
    public void scan(IntFunction<AnalogSignal> inputs) {
        if (fault != null) {
            return;
        }
        boolean waiting = receive(inputs);
        if (isPaused() || Arrays.stream(received).anyMatch(ReceivedSignal::isExpected)) {
            settled = !waiting;
            return;
        }
        for (int i = 0; i < received.length; i++) {
            numbers[program.inputs().get(i).slot()] = received[i].isLost() ? 0 : received[i].lastValue().value();
        }
        System.arraycopy(numbers, 0, numbersBefore, 0, numbers.length);
        System.arraycopy(switches, 0, switchesBefore, 0, switches.length);
        System.arraycopy(timers, 0, timersBefore, 0, timers.length);
        try {
            Statement.runAll(program.statements, this);
            // The counters are left out: if only they have changed, they do not change again.
            settled = !waiting && Arrays.equals(numbers, numbersBefore) && Arrays.equals(switches, switchesBefore)
                && Arrays.equals(timers, timersBefore) && Arrays.stream(waits).allMatch(wait -> wait == 0);
        } catch (Expression.Fault e) {
            fault = e.error;
            settled = true;
            program.outputs().forEach(output -> numbers[output.slot()] = 0);
        }
    }

    /** Returns whether time alone can change something. */
    private boolean receive(IntFunction<AnalogSignal> inputs) {
        boolean waiting = false;
        boolean returned = false;
        for (int i = 0; i < received.length; i++) {
            boolean wasLost = received[i].isLost();
            waiting |= received[i].update(inputs.apply(i));
            returned |= wasLost && !received[i].isLost();
        }
        if (returned && isPaused()) {
            // The other inputs may come from programs that are paused because this one is. If every program
            // waited for all of its inputs, they would wait for each other forever.
            for (int i = 0; i < received.length; i++) {
                if (program.needs(i)) {
                    received[i].expectAgain();
                }
            }
            return true;
        }
        return waiting;
    }

    /** Whether the program does not run because it has lost an input. */
    public boolean isPaused() {
        for (int i = 0; i < received.length; i++) {
            if (isLost(i) && program.needs(i)) {
                return true;
            }
        }
        return false;
    }

    /** Whether there is no signal on this input, and not only for a moment. */
    public boolean isLost(int input) {
        return received[input].isLost();
    }

    /** Whether the outputs are valid. Otherwise the controller sends no signals, so that machines stop safely. */
    public boolean isSending() {
        return fault == null && !isPaused();
    }

    /**
     * Whether another scan with the same inputs would change nothing. The controller can then wait for
     * an input to change.
     */
    public boolean isSettled() {
        return settled;
    }

    /** What stopped the program, if it has stopped. */
    public Optional<ProgramError> fault() {
        return Optional.ofNullable(fault);
    }

    /** The last signal that was received. */
    public AnalogSignal input(int index) {
        return received[index].lastValue();
    }

    public AnalogSignal output(int index) {
        return signal(program.outputs().get(index));
    }

    private AnalogSignal signal(Program.Connection connection) {
        return new AnalogSignal((int) numbers[connection.slot()]);
    }

    /** Everything that {@link Program#resume} needs to continue. */
    public ProgramState state() {
        Map<String, Double> savedNumbers = new HashMap<>();
        Map<String, Boolean> savedSwitches = new HashMap<>();
        program.symbols.forEach((name, symbol) -> {
            if (symbol.kind().isSwitch()) {
                savedSwitches.put(name, switches[symbol.slot()]);
            } else if (!Double.isNaN(numbers[symbol.slot()])) {
                savedNumbers.put(name, numbers[symbol.slot()]);
            }
        });
        Set<String> lostInputs = new HashSet<>();
        for (int i = 0; i < received.length; i++) {
            Program.Connection input = program.inputs().get(i);
            // A signal can have arrived after the last scan.
            savedNumbers.put(input.name(), (double) received[i].lastValue().value());
            if (isLost(i)) {
                lostInputs.add(input.name());
            }
        }
        Map<String, Integer> savedTimers = new HashMap<>();
        for (int i = 0; i < timers.length; i++) {
            savedTimers.put(program.timers.get(i).name(), timers[i]);
        }
        Map<String, Boolean> savedCounters = new HashMap<>();
        for (int i = 0; i < counters.length; i++) {
            savedCounters.put(program.counters.get(i), counters[i]);
        }
        Map<String, ProgramState.Pid> savedPids = new HashMap<>();
        for (int i = 0; i < integrals.length; i++) {
            savedPids.put(program.pids.get(i).name(), new ProgramState.Pid(integrals[i], lastValues[i], waits[i]));
        }
        return new ProgramState(savedNumbers, savedSwitches, savedTimers, savedCounters, savedPids, lostInputs, fault());
    }

    void restore(ProgramState state) {
        program.symbols.forEach((name, symbol) -> {
            if (symbol.kind().isSwitch()) {
                switches[symbol.slot()] = state.switches().getOrDefault(name, switches[symbol.slot()]);
            } else {
                double number = state.numbers().getOrDefault(name, Double.NaN);
                boolean possible = switch (symbol.kind()) {
                    case INPUT, OUTPUT -> number == Math.rint(number) && AnalogSignal.isValid((int) number);
                    default -> Double.isFinite(number);
                };
                if (possible) {
                    numbers[symbol.slot()] = number;
                }
            }
        });
        for (int i = 0; i < received.length; i++) {
            Program.Connection input = program.inputs().get(i);
            AnalogSignal last = signal(input);
            received[i] = state.lostInputs().contains(input.name()) ? ReceivedSignal.lost(last) : ReceivedSignal.afterLoading(last);
        }
        for (int i = 0; i < timers.length; i++) {
            Parser.Timed timer = program.timers.get(i);
            timers[i] = Math.clamp(state.timers().getOrDefault(timer.name(), TIMER_OFF), TIMER_OFF, timer.duration());
        }
        for (int i = 0; i < counters.length; i++) {
            counters[i] = state.counters().getOrDefault(program.counters.get(i), false);
        }
        for (int i = 0; i < integrals.length; i++) {
            Parser.Timed pid = program.pids.get(i);
            ProgramState.Pid saved = state.pids().get(pid.name());
            if (saved != null) {
                integrals[i] = Double.isFinite(saved.integral()) ? saved.integral() : 0;
                lastValues[i] = Double.isFinite(saved.lastValue()) ? saved.lastValue() : Double.NaN;
                waits[i] = Math.clamp(saved.scansToWait(), 0, pid.duration());
            }
        }
        fault = state.fault().filter(error -> error.kind().isFault() && error.line() > 0 && error.column() > 0)
            .map(error -> new ProgramError(error.kind(), error.line(), error.column(), List.of())).orElse(null);
        settled = fault != null;
    }
}
