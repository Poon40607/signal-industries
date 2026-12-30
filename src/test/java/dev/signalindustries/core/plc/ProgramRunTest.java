package dev.signalindustries.core.plc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.signalindustries.core.plc.ProgramError.Kind;
import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** What programs calculate, scan by scan. */
class ProgramRunTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        1 + 2 * 3                | 7
        (1 + 2) * 3              | 9
        10 - 4 - 3               | 3
        100 / 10 / 5             | 2
        2 * 7 mod 4              | 2
        17 mod 5                 | 2
        -1 mod 10 + 0            | 9
        (0 - 21) mod 10          | 9
        10 + 7 mod -4            | 9
        8 mod -4                 | 0
        5 - -3                   | 8
        --7                      | 7
        -2 * -3                  | 6
        1.5 * 3                  | 5
        1.25 * 2                 | 3
        2.4                      | 2
        0 - 5                    | 0
        70000                    | 65535
        1000000 * 1000000        | 65535
        0 - 1000000 * 1000000    | 0
        a                        | 40000
        a / 2 + b                | 20100
        on                       | 65535
        off                      | 0
        a > b                    | 65535
        a <= b                   | 0
        """)
    void calculates(String expression, int expected) {
        assertEquals(expected, evaluate(expression));
    }

    /** The input {@code a} is 40000, which counts as on, and {@code b} is 100, which counts as off. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        1 < 2                    | true
        2 < 2                    | false
        2 <= 2                   | true
        3 > 2                    | true
        2 > 2                    | false
        2 >= 2                   | true
        1 >= 2                   | false
        2 == 2                   | true
        2 == 3                   | false
        2 != 3                   | true
        2 != 2                   | false
        0.1 + 0.2 == 0.3         | false
        on == on                 | true
        on == off                | false
        off != on                | true
        on != on                 | false
        a == on                  | true
        off == b                 | true
        a == b                   | false
        a                        | true
        b                        | false
        (a)                      | true
        not b                    | true
        not a == b               | true
        not not a                | true
        off or on                | true
        off or off or off        | false
        on and on and off        | false
        on and on                | true
        on or on and off         | true
        (on or on) and off       | false
        off and on or on         | true
        not off and off          | false
        off and 1 / 0 > 1        | false
        on or 1 / 0 > 1          | true
        """)
    void decides(String condition, boolean expected) {
        assertEquals(expected, evaluate("(" + condition + ") == on") != 0);
        // An "if" and an assignment have to agree.
        ProgramRun run = start("input a = white\ninput b = red\noutput out = blue\n"
            + "if " + condition + " then out = 1 else out = 2 end");
        scan(run, 40_000, 100);
        assertEquals(expected ? 1 : 2, run.output(0).value());
    }

    private static int evaluate(String expression) {
        ProgramRun run = start("input a = white\ninput b = red\noutput out = blue\nout = " + expression);
        scan(run, 40_000, 100);
        assertEquals(Optional.empty(), run.fault());
        return run.output(0).value();
    }

    @Test
    void anInputIsOnFromHalfTheRangeAsForAllDevices() {
        ProgramRun run = start("input a = white\noutput out = blue\nout = a == on");
        scan(run, AnalogSignal.DIGITAL_THRESHOLD - 1);
        assertEquals(0, run.output(0).value());
        scan(run, AnalogSignal.DIGITAL_THRESHOLD);
        assertEquals(AnalogSignal.MAX_VALUE, run.output(0).value());
    }

    @Test
    void takesTheFirstBranchThatFits() {
        ProgramRun run = start("""
            input a = white
            output out = blue
            if a > 30 then
              out = 3
            elseif a > 20 then
              out = 2
            elseif a > 10 then out = 1
            else
              out = 9
            end
            """);
        assertEquals(List.of(9, 1, 2, 3), outputs(run, 5, 15, 25, 35));
    }

    @Test
    void nestsBlocks() {
        ProgramRun run = start("""
            input a = white
            output out = blue
            out = 0
            if a > 10 then
              if a > 20 then out = 2 else out = 1 end
              out = out + 10
            end
            """);
        assertEquals(List.of(0, 11, 12), outputs(run, 5, 15, 25));
    }

    @Test
    void remembersVariablesAndOutputs() {
        ProgramRun run = start("""
            input a = white
            output out = blue
            output kept = red
            var sum = 0.5
            var seen = off
            sum = sum + a
            seen = seen or a > 5
            out = sum * 2
            if a == 7 then kept = 70 end
            """);
        assertEquals(List.of(5, 19, 21), outputs(run, 2, 7, 1));
        assertEquals(70, run.output(1).value());
    }

    @Test
    void readingAnOutputGivesWhatItSends() {
        ProgramRun run = start("output out = blue\noutput copy = red\nout = 70000\ncopy = out - 65530.4");
        scan(run);
        assertEquals(5, run.output(1).value());
    }

    @Test
    void wordsAreNotCaseSensitiveAndCanBeThai() {
        ProgramRun run = start("INPUT ระดับน้ำ = White # น้ำ\r\n\tOutput Pump = BLUE\r\nPUMP = ระดับน้ำ + 1");
        scan(run, 41);
        assertEquals(42, run.output(0).value());
        assertEquals("ระดับน้ำ", run.program().inputs().getFirst().name());
    }

    @Test
    void mapsColorsToChannels() throws ProgramException {
        Program program = Program.compile("input a = white\ninput b = light_gray\noutput c = black");
        assertEquals(List.of(0, 8), program.inputs().stream().map(Program.Connection::channel).toList());
        assertEquals(List.of(15), program.outputs().stream().map(Program.Connection::channel).toList());
    }

    /** The condition turns on in scan 2, so a timer for n ticks turns on in scan 2 + n. */
    @ParameterizedTest
    @CsvSource({"1 ticks, 1", "1 tick, 1", "3 ticks, 3", "0.25 s, 5", "2 s, 40", "1.1s, 22", "0.01 min, 12",
        /* 0.07 * 1200 is 84.00000000000001 */ "0.07 min, 84"})
    void timersTurnOnAfterExactlyTheirDuration(String duration, int ticks) {
        ProgramRun run = start("input a = white\noutput out = blue\ntimer t = a > 0 for " + duration + "\nout = t");
        scan(run, 0);
        scan(run, 0);
        for (int i = 0; i < ticks; i++) {
            scan(run, 1);
            assertEquals(0, run.output(0).value(), i + " ticks after the condition turned on");
        }
        scan(run, 1);
        assertEquals(AnalogSignal.MAX_VALUE, run.output(0).value());
        scan(run, 0);
        assertEquals(0, run.output(0).value(), "off as soon as the condition is off");
    }

    @Test
    void timersStartAgainAfterABreak() {
        ProgramRun run = start("input a = white\noutput out = blue\ntimer t = a > 0 for 2 ticks\nif t then out = 1 else out = 0 end");
        assertEquals(List.of(0, 0, 0, 0, 0, 1, 1), outputs(run, 1, 1, 0, 1, 1, 1, 1));
    }

    @Test
    void countersCountOnlyWhenTheConditionTurnsOn() {
        ProgramRun run = start("""
            input a = white
            input clear = red
            output out = blue
            counter c = a > 0 reset clear > 0
            out = c
            """);
        int[][] steps = {{0, 0, 0}, {1, 0, 1}, {1, 0, 1}, {0, 0, 1}, {1, 0, 2}, {1, 1, 0}, {1, 0, 0}, {0, 1, 0},
            {1, 1, 0}, {0, 0, 0}, {1, 0, 1}};
        for (int[] step : steps) {
            scan(run, step[0], step[1]);
            assertEquals(step[2], run.output(0).value());
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        x = 1 / a                                 | DIVISION_BY_ZERO | 9
        x = 5 + 3 mod (a * 2)                     | DIVISION_BY_ZERO | 13
        x = big * big                             | RESULT_TOO_LARGE | 11
        """)
    void stopsWithAllOutputsAtZero(String line, Kind kind, int column) {
        String huge = "1" + "0".repeat(200);
        ProgramRun run = start("input a = white\noutput out = blue\noutput second = red\nvar x = 0\nvar big = " + huge
            + "\nout = 5\nsecond = 6\nif a == 0 then\n  " + line + "\nend");
        scan(run, 1);
        assertEquals(Optional.empty(), run.fault());
        assertEquals(5, run.output(0).value());
        scan(run, 0);
        assertEquals(new ProgramError(kind, 9, column, List.of()), run.fault().orElseThrow());
        scan(run, 1);
        assertTrue(run.fault().isPresent(), "a fault stays until the program is started again");
        assertEquals(0, run.output(0).value());
        assertEquals(0, run.output(1).value());
        assertTrue(run.isSettled());
    }

    @Test
    void waitsForInputsWhenNothingChanges() {
        ProgramRun run = start("""
            input a = white
            output out = blue
            timer t = a > 0 for 3 ticks
            out = 0
            if t then out = a end
            """);
        scan(run, 0);
        assertTrue(run.isSettled(), "even though the output is set twice");
        for (int i = 0; i < 4; i++) {
            scan(run, 7);
            assertFalse(run.isSettled(), "the timer is running");
        }
        scan(run, 7);
        assertTrue(run.isSettled(), "the timer has finished");
    }

    @ParameterizedTest
    @ValueSource(strings = {"var x = 0\nx = x + 1", "var x = off\nx = not x"})
    void neverWaitsWhileAVariableChanges(String program) {
        ProgramRun run = start(program);
        for (int i = 0; i < 5; i++) {
            scan(run);
            assertFalse(run.isSettled());
        }
    }

    @Test
    void variablesStartWithTheirFirstValue() {
        ProgramRun run = start("output out = blue\nvar a = -5\nvar b = 2.5\nvar c = on\nif c then out = a + 10 * b end");
        scan(run);
        assertEquals(20, run.output(0).value());
    }

    @Test
    void anEmptyProgramIsValid() {
        ProgramRun run = start("\n  # nothing\n");
        scan(run);
        assertTrue(run.isSettled());
        assertEquals(0, run.program().size());
    }

    private static ProgramRun start(String source) {
        try {
            return Program.compile(source).start();
        } catch (ProgramException e) {
            throw new AssertionError(e.getMessage() + "\n" + source, e);
        }
    }

    private static void scan(ProgramRun run, int... inputs) {
        run.scan(i -> new AnalogSignal(inputs[i]));
    }

    /** The first output after each scan, with one input that takes these values. */
    private static List<Integer> outputs(ProgramRun run, int... inputs) {
        List<Integer> outputs = new ArrayList<>();
        for (int input : inputs) {
            scan(run, input);
            outputs.add(run.output(0).value());
        }
        return outputs;
    }
}
