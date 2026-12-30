package dev.signalindustries.core.plc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.signalindustries.core.plc.ProgramError.Kind;
import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The statements "pid" and "filter": first each part alone with values calculated by hand, then a
 * simulated tank that they control.
 */
class PidControlTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        pid x = a to 1000 gain 2                          | 900  | 200
        pid x = a to 1000 gain 2                          | 1100 | 0
        pid x = a to 1000 gain 0.5 limit -500 to 500      | 1100 | -50
        pid x = a to 1000 gain 0.5 limit -500 to 500      | 9000 | -500
        pid x = a to 1000 gain 2 limit 10 to 150          | 900  | 150
        pid x = a to 1000 gain 2 limit 10 to 150          | 1000 | 10
        pid x = a to 1000 gain -2                         | 1100 | 200
        pid x = a to 1000 gain -2                         | 900  | 0
        pid x = a / 2 to 100 + 400 gain 1 + 1             | 900  | 100
        pid x = a to 60000 gain 9 limit 0 to 64000        | 1    | 64000
        """)
    void actsInProportionToTheError(String statement, int value, int expected) {
        assertEquals(List.of(expected), results(start(statement), value));
    }

    @Test
    void theHighestResultIsAFullSignalUnlessThereIsALimit() {
        ProgramRun run = compile("input a = white\noutput out = blue\npid x = a to 60000 gain 9\nout = x == 65535");
        run.scan(i -> AnalogSignal.ZERO);
        assertEquals(AnalogSignal.FULL, run.output(0));
    }

    /** The error is 100, so the integral adds 2 * 100 in 10 ticks. */
    @Test
    void addsUpTheErrorOverTime() {
        ProgramRun run = start("pid x = a to 1000 gain 2 integral 10 ticks every 1 tick");
        assertEquals(List.of(220, 240, 260), results(run, 900, 900, 900));
        assertEquals(List.of(60, 60), results(run, 1000, 1000), "it stays when the target is reached");
        assertEquals(List.of(49), results(run, 1005), "and shrinks beyond it");
    }

    /** The same after 5 ticks, whatever the interval is. */
    @Test
    void calculatesOnlyInEachInterval() {
        assertEquals(List.of(300, 300, 300, 300, 300, 400, 400),
            results(start("pid x = a to 1000 gain 2 every 5 ticks integral 10 ticks"), 900, 900, 900, 900, 900, 900, 900));
        assertEquals(List.of(100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 200),
            results(start("pid x = a to 1000 gain 1"), 900, 800, 800, 800, 800, 800, 800, 800, 800, 800, 800),
            "10 ticks if nothing else is given");
    }

    /** The value falls by 10 in an interval of 2 ticks, so 4 ticks are worth 20. */
    @Test
    void brakesWhenTheValueChanges() {
        assertEquals(List.of(900, 900, 930, 930, 910, 910, 880),
            results(start("pid x = a to 1000 gain 1 derivative 4 ticks every 2 ticks"), 100, 100, 90, 90, 90, 90, 100));
    }

    @Test
    void aNewTargetCausesNoJumpOfTheDerivative() {
        ProgramRun run = start("pid x = a to b gain 1 derivative 1 s every 1 tick");
        assertEquals(900, scan(run, 100, 1000));
        assertEquals(1900, scan(run, 100, 2000));
    }

    /** Otherwise the result would stay at its limit for as long as the error was there. */
    @Test
    void theIntegralDoesNotGrowBeyondALimit() {
        ProgramRun run = start("pid x = a to 10000 gain 1 integral 1 tick limit 0 to 100 every 1 tick");
        assertEquals(Collections.nCopies(50, 100), results(run, IntStream.range(0, 50).map(i -> 0).toArray()));
        assertEquals(List.of(0), results(run, 10_000));
        assertEquals(Collections.nCopies(50, 0), results(run, IntStream.range(0, 50).map(i -> 20_000).toArray()));
        assertEquals(List.of(20), results(run, 9_990));
    }

    /** One step of the integral is worth 100 here, more than what is left up to the limit. */
    @Test
    void theIntegralFillsTheRangeUpToTheLimit() {
        String statement = "pid x = a to 1000 gain 1 integral 1 tick limit -150 to 150 every 1 tick";
        ProgramRun run = start(statement);
        assertEquals(List.of(150, 150, 50), results(run, 900, 900, 1000), "50 are left when the error is gone");
        run = start(statement);
        assertEquals(List.of(-150, -150, -50), results(run, 1100, 1100, 1000));
    }

    /**
     * While the value rises quickly, the derivative lets the integral grow to 240, far above the limit.
     * From then on it loses 10 in each scan.
     */
    @Test
    void theIntegralCanAlwaysShrinkBackFromALimit() {
        ProgramRun run = start("pid x = a to 1000 gain 1 integral 1 tick derivative 10 ticks limit 0 to 100 every 1 tick");
        assertEquals(List.of(100, 0, 100, 0), results(run, 700, 760, 760, 1010));
        assertEquals(Collections.nCopies(13, 100), results(run, IntStream.range(0, 13).map(i -> 1010).toArray()));
        assertEquals(List.of(90, 80), results(run, 1010, 1010));
    }

    @Test
    void aResetWorksAtOnceAndForgetsEverything() {
        ProgramRun run = start(
            "pid x = a to 1000 gain 2 integral 10 ticks derivative 10 ticks limit 5 to 5000 every 3 ticks reset b > 0");
        assertEquals(260, scan(run, 900, 0));
        assertEquals(5, scan(run, 900, 1));
        assertEquals(5, scan(run, 900, 1));
        assertTrue(run.isSettled());
        assertEquals(1300, scan(run, 500, 0), "no integral, and no derivative of what happened before");
    }

    @Test
    void restsWhenNothingChangesAndNoticesTheNextChangeAtOnce() {
        ProgramRun run = start("pid x = a to 1000 gain 1 integral 1 s");
        results(run, 1000, 1000);
        assertTrue(run.isSettled(), "the target was reached from the start");
        assertEquals(150, scan(run, 900, 0));
        for (int i = 0; i < 9; i++) {
            assertFalse(run.isSettled(), "the next interval has not started");
            assertEquals(150, scan(run, 1000, 0));
        }
        assertEquals(50, scan(run, 1000, 0));
        for (int i = 0; i < 10; i++) {
            assertFalse(run.isSettled());
            assertEquals(50, scan(run, 1000, 0));
        }
        assertTrue(run.isSettled(), "the last calculation changed nothing");
        assertEquals(200, scan(run, 900, 0));
    }

    /** Only the integral changes, hidden by the lower limit, until it is large enough after 41 scans. */
    @Test
    void doesNotRestWhileOnlyTheIntegralChanges() {
        ProgramRun run = start("pid x = a to 1000 gain 1 integral 10 ticks limit 500 to 5000 every 1 tick");
        for (int i = 0; i < 40; i++) {
            assertEquals(500, scan(run, 900, 0));
            assertFalse(run.isSettled());
        }
        assertEquals(510, scan(run, 900, 0));
    }

    /** The derivative holds the result at its limit. It is over in the next interval, although no input changes. */
    @Test
    void doesNotRestWhileTheDerivativeActs() {
        ProgramRun run = start("pid x = a to 1000 gain 1 derivative 10 ticks limit 0 to 100 every 2 ticks");
        assertEquals(List.of(0, 0, 100, 100, 100), results(run, 2000, 2000, 950, 940, 940));
        assertFalse(run.isSettled());
        assertEquals(List.of(100, 60), results(run, 940, 940));
    }

    /** Each scan removes a quarter of the distance. */
    @Test
    void aFilterStartsAtItsValueAndFollowsIt() {
        ProgramRun run = start("filter x = a over 3 ticks");
        assertEquals(List.of(1000, 1000, 1250, 1438, 1578), results(run, 1000, 1000, 2000, 2000, 2000));
        assertEquals(List.of(500, 750), results(start("filter x = a over 1 tick"), 500, 1000));
    }

    @Test
    void aFilterReachesItsValueExactly() {
        ProgramRun run = compile("input a = white\noutput out = blue\nfilter x = a over 3 ticks\nout = x == a");
        run.scan(i -> new AnalogSignal(1000));
        assertTrue(run.output(0).isOn());
        int scans = 0;
        do {
            run.scan(i -> new AnalogSignal(2000));
            scans++;
        } while (!run.isSettled());
        assertTrue(run.output(0).isOn());
        // 1000 * 0.75^41 is below 0.01. Another scan sees that nothing changes any more.
        assertEquals(42, scans);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        pid x = a * big to 0 gain big                 | RESULT_TOO_LARGE | 5
        pid x = a to 0 gain 1 / (a - 1)               | DIVISION_BY_ZERO | 23
        filter x = (2 * a - 1) * big over 3 ticks     | RESULT_TOO_LARGE | 8
        """)
    void aFaultStopsTheProgram(String statement, Kind kind, int column) {
        ProgramRun run = compile("input a = white\noutput out = blue\nvar big = 1" + "0".repeat(308) + "\n"
            + statement + "\nout = 5");
        run.scan(i -> AnalogSignal.ZERO);
        assertTrue(run.fault().isEmpty());
        for (int i = 0; i < 10; i++) {
            run.scan(input -> new AnalogSignal(1));
        }
        assertEquals(new ProgramError(kind, 4, column, List.of()), run.fault().orElseThrow());
        assertEquals(0, run.output(0).value());
        assertTrue(run.isSettled());
    }

    /** These words are newer than the first programs. */
    @Test
    void theNewWordsCanStillBeNames() {
        ProgramRun run = compile("""
            input  filter = white
            output pid = blue
            var to = 1
            var gain = 2
            var over = 3
            var integral = 4
            var derivative = 5
            var limit = 6
            var every = 7
            pid = filter * gain + to + over + integral + derivative + limit + every
            """);
        run.scan(i -> new AnalogSignal(10));
        assertEquals(46, run.output(0).value());

        run = compile("input filter = white\noutput pid = blue\nvar to = 100\nvar gain = 2\n"
            + "filter over = filter over 1 tick\npid limit = over to to gain gain limit 0 to 500\npid = limit");
        run.scan(i -> new AnalogSignal(10));
        assertEquals(180, run.output(0).value());
    }

    /**
     * The tank and the pump of the mod: 16 buckets, and up to one bucket per second. Something else takes
     * a constant amount of water. The level reaches the program, and its output the pump, some ticks later.
     */
    private static final class Tank {
        private static final long CAPACITY = 16 * 81_000;
        private static final long PUMP = 4050;
        private static final int DELAY = 3;

        private final ProgramRun run;
        private final Deque<AnalogSignal> delayed = new ArrayDeque<>(Collections.nCopies(DELAY, AnalogSignal.ZERO));
        private final boolean pumpEmpties;
        private long amount;
        private double highest;

        Tank(String statement, boolean pumpEmpties) {
            run = compile("input level = white\noutput pump = blue\n" + statement + "\npump = flow");
            this.pumpEmpties = pumpEmpties;
        }

        /** @param flow of the water that something else takes or adds, in percent of what the pump can move */
        void run(int seconds, int flow) {
            highest = 0;
            for (int tick = 0; tick < seconds * 20; tick++) {
                run.scan(i -> AnalogSignal.ofFraction(amount, CAPACITY));
                delayed.add(run.output(0));
                long pumped = delayed.remove().scaleTo(PUMP) - PUMP * flow / 100;
                amount = Math.clamp(amount + (pumpEmpties ? -pumped : pumped), 0, CAPACITY);
                highest = Math.max(highest, level());
            }
        }

        /** In percent. */
        double level() {
            return 100.0 * amount / CAPACITY;
        }
    }

    private static final double TARGET = 100.0 * 40_000 / 65_535;

    /** The pump has to run at 40%, and without an integral it needs an error of 40% / gain for that. */
    @ParameterizedTest
    @CsvSource({"1, 40", "2, 20", "4, 10", "8, 5"})
    void aGainAloneLeavesAnError(int gain, double error) {
        Tank tank = new Tank("pid flow = level to 40000 gain " + gain, false);
        tank.run(240, 40);
        assertEquals(TARGET - error, tank.level(), 0.1);
    }

    @Test
    void anIntegralReachesTheTargetAndCorrectsDisturbances() {
        Tank tank = new Tank("pid flow = level to 40000 gain 4 integral 20 s", false);
        tank.run(35, 40);
        assertEquals(TARGET, tank.level(), 2);
        tank.run(200, 40);
        assertEquals(TARGET, tank.level(), 0.05);
        tank.run(5, 80);
        assertTrue(tank.level() < TARGET - 3, "the disturbance cannot be seen: " + tank.level());
        tank.run(200, 80);
        assertEquals(TARGET, tank.level(), 0.05);
        // Not 0, because the pump cannot take water back out of the tank.
        tank.run(200, 10);
        assertEquals(TARGET, tank.level(), 0.05);
    }

    /** The pump runs at full power for a long time while the tank fills. */
    @Test
    void hardlyOvershootsAfterALongStart() {
        Tank tank = new Tank("pid flow = level to 40000 gain 4 integral 10 s", false);
        tank.run(240, 40);
        assertEquals(TARGET, tank.level(), 0.05);
        assertTrue(tank.highest < TARGET + 2, "highest level: " + tank.highest);
    }

    @Test
    void aNegativeGainControlsAPumpThatEmptiesTheTank() {
        Tank tank = new Tank("pid flow = level to 40000 gain -4 integral 20 s", true);
        tank.run(240, 40);
        assertEquals(TARGET, tank.level(), 0.05);
    }

    /** Runs a statement about x with the inputs a and b. The output is x + 1000, so that negative results can be seen. */
    private static ProgramRun start(String statement) {
        return compile("input a = white\ninput b = red\noutput out = blue\n" + statement + "\nout = x + 1000");
    }

    private static ProgramRun compile(String source) {
        try {
            return Program.compile(source).start();
        } catch (ProgramException e) {
            throw new AssertionError(e.getMessage() + "\n" + source, e);
        }
    }

    private static int scan(ProgramRun run, int a, int b) {
        run.scan(i -> new AnalogSignal(i == 0 ? a : b));
        assertTrue(run.fault().isEmpty());
        return run.output(0).value() - 1000;
    }

    /** The result after each scan, while a takes these values. */
    private static List<Integer> results(ProgramRun run, int... values) {
        return IntStream.of(values).mapToObj(a -> scan(run, a, 0)).toList();
    }
}
