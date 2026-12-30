package dev.signalindustries.core.plc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.signalindustries.core.plc.ProgramError.Kind;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.core.signal.ReceivedSignal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** What is saved of a program, and what damaged data can do. {@link RandomProgramTest} compares whole runs. */
class ProgramStateTest {
    private static final String PROGRAM = """
        input in = white
        output out = blue
        output other = red
        var number = 1
        var switch = off
        timer late = in > 10 for 5 ticks
        counter count = in reset off
        filter smooth = in over 4 ticks
        pid flow = in to 100 gain 1 integral 10 ticks derivative 2 ticks every 7 ticks
        number = number + 1
        switch = in > 10
        out = number
        other = flow
        """;

    @Test
    void containsEveryNameOnce() throws ProgramException {
        ProgramRun run = Program.compile(PROGRAM).start();
        scan(run, 3, 40);
        ProgramState state = run.state();
        assertEquals(Set.of("in", "out", "other", "number", "count", "smooth", "flow"), state.numbers().keySet());
        assertEquals(4, state.numbers().get("number"));
        assertEquals(4, state.numbers().get("out"));
        assertEquals(Map.of("switch", true, "late", false), state.switches());
        assertEquals(Map.of("late", 2), state.timers());
        assertEquals(Map.of("count", false), state.counters());
        assertEquals(40, state.pids().get("flow").lastValue());
        assertEquals(Set.of(), state.lostInputs());
        assertEquals(Optional.empty(), state.fault());
    }

    @Test
    void aNewProgramHasAStateToo() throws ProgramException {
        Program program = Program.compile(PROGRAM);
        ProgramState state = program.start().state();
        assertFalse(state.numbers().containsKey("smooth"), "a filter has no value before the first scan");
        ProgramRun resumed = program.resume(state);
        ProgramRun fresh = program.start();
        for (int i = 0; i < 20; i++) {
            scan(resumed, 1, 40);
            scan(fresh, 1, 40);
            assertEquals(fresh.state(), resumed.state());
        }
    }

    /** The controller sends the saved outputs until its inputs have arrived. */
    @Test
    void waitsForItsInputsAfterLoading() throws ProgramException {
        Program program = Program.compile(PROGRAM);
        ProgramRun run = program.start();
        scan(run, 3, 40);
        ProgramRun loaded = program.resume(run.state());
        assertEquals(4, loaded.output(0).value());
        assertFalse(loaded.isSettled(), "it has to notice when its inputs arrive");
        for (int i = 0; i < ReceivedSignal.TIMEOUT_AFTER_LOADING; i++) {
            loaded.scan(input -> null);
            assertTrue(loaded.isSending());
            assertFalse(loaded.isSettled());
            assertEquals(run.state(), loaded.state());
        }
        loaded.scan(input -> null);
        assertTrue(loaded.isPaused());
        scan(loaded, 1, 40);
        assertEquals(5, loaded.output(0).value());
    }

    @Test
    void aLostInputStaysLost() throws ProgramException {
        Program program = Program.compile("input in = white\noutput out = blue\nif missing in then out = 1 else out = 2 end");
        ProgramRun run = program.start();
        for (int i = 0; i < 30; i++) {
            run.scan(input -> null);
        }
        assertEquals(1, run.output(0).value());
        assertEquals(Set.of("in"), run.state().lostInputs());
        ProgramRun loaded = program.resume(run.state());
        loaded.scan(input -> null);
        assertEquals(1, loaded.output(0).value(), "it does not wait for a signal that was not there before");
    }

    /** A paused program does not calculate, but it still notices its inputs. */
    @Test
    void containsSignalsThatArriveDuringAPause() throws ProgramException {
        ProgramRun run = Program.compile("input a = white\ninput b = red\noutput out = blue\nout = a + b").start();
        scan(run, 1, 40);
        for (int i = 0; i < ReceivedSignal.TIMEOUT + 5; i++) {
            run.scan(input -> input == 0 ? new AnalogSignal(50) : null);
        }
        assertTrue(run.isPaused());
        assertEquals(Map.of("a", 50.0, "b", 40.0, "out", 80.0 + 10), run.state().numbers());
        run.scan(input -> input == 0 ? new AnalogSignal(60) : null);
        assertEquals(Map.of("a", 60.0, "b", 40.0, "out", 80.0 + 10), run.state().numbers());
    }

    @Test
    void aFaultStays() throws ProgramException {
        Program program = Program.compile("input in = white\noutput out = blue\nout = 5 / in");
        ProgramRun run = program.start();
        scan(run, 1, 0);
        ProgramError fault = new ProgramError(Kind.DIVISION_BY_ZERO, 3, 9, List.of());
        assertEquals(Optional.of(fault), run.fault());
        ProgramRun loaded = program.resume(run.state());
        scan(loaded, 5, 1);
        assertEquals(Optional.of(fault), loaded.fault());
        assertFalse(loaded.isSending());
        assertTrue(loaded.isSettled());
    }

    @Test
    void ignoresWhatTheProgramDoesNotHave() throws ProgramException {
        ProgramState other = Program.compile("var in = on\nvar number = off\nvar x = 5\ntimer t = on for 1 s").start().state();
        assertStartsAsNew(other);
    }

    @Test
    void correctsImpossibleValues() throws ProgramException {
        for (double number : new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertStartsAsNew(new ProgramState(
                Map.of("in", number, "out", number, "other", number, "number", number, "count", number, "smooth", number, "flow", number),
                Map.of(), Map.of(), Map.of(), Map.of("flow", new ProgramState.Pid(number, number, -5)), Set.of("out", "x"),
                Optional.of(new ProgramError(Kind.EXPECTED, 1, 1, List.of("x")))));
        }
        for (double number : new double[] {-1, 65_536, 0.5, 1e300, -1e300}) {
            assertStartsAsNew(new ProgramState(Map.of("in", number, "out", number, "other", number),
                Map.of(), Map.of("late", -7), Map.of(), Map.of(), Set.of(),
                Optional.of(new ProgramError(Kind.DIVISION_BY_ZERO, 0, 1, List.of()))));
        }
    }

    @Test
    void limitsTimes() throws ProgramException {
        Program program = Program.compile(PROGRAM);
        ProgramRun run = program.resume(new ProgramState(Map.of(), Map.of(), Map.of("late", Integer.MAX_VALUE), Map.of(),
            Map.of("flow", new ProgramState.Pid(3, 4, Integer.MAX_VALUE)), Set.of(), Optional.empty()));
        assertEquals(Map.of("late", 5), run.state().timers());
        assertEquals(new ProgramState.Pid(3, 4, 7), run.state().pids().get("flow"));
    }

    private static void assertStartsAsNew(ProgramState state) throws ProgramException {
        Program program = Program.compile(PROGRAM);
        ProgramRun run = program.resume(state);
        ProgramRun fresh = program.start();
        for (int i = 0; i < 20; i++) {
            assertEquals(fresh.state(), run.state());
            scan(run, 1, 40);
            scan(fresh, 1, 40);
        }
        assertTrue(run.output(0).value() > 10);
    }

    private static void scan(ProgramRun run, int times, int input) {
        for (int i = 0; i < times; i++) {
            run.scan(index -> new AnalogSignal(input));
        }
    }
}
