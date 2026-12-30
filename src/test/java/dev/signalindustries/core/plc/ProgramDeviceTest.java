package dev.signalindustries.core.plc;

import static dev.signalindustries.core.signal.ReceivedSignal.TIMEOUT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.signalindustries.core.network.PortSpec;
import dev.signalindustries.core.network.SignalDevice;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.network.SignalNode;
import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProgramDeviceTest {
    private static final int WHITE = 0;
    private static final int BLUE = 11;
    private static final int RED = 14;
    private static final int GREEN = 13;
    /** The input arrives in the second step, and the signals of a scan reach the cables in the step after it. */
    private static final int STEPS_TO_FIRST_OUTPUT = 3;

    private final SignalEngine engine = new SignalEngine();
    private final List<SignalNode> cables = List.of(engine.addCable(), engine.addCable());
    private int changes;

    @Test
    void readsTheStrongestCableAndWritesToAll() throws ProgramException {
        source(cables.get(0), 300);
        SignalDevice strongest = source(cables.get(1), 500);
        start("input a = white\noutput b = blue\nb = a + 1");
        steps(STEPS_TO_FIRST_OUTPUT);
        assertEquals(501, signal(0, BLUE));
        assertEquals(501, signal(1, BLUE));
        assertEquals(300, signal(0, WHITE), "the cables stay separate");
        engine.removeDevice(strongest);
        source(cables.get(1), 200);
        steps(3);
        assertEquals(301, signal(0, BLUE), "now the first cable is stronger");
    }

    @Test
    void startsWhenItsInputsHaveArrived() throws ProgramException {
        ProgramDevice device = start("input a = white\noutput b = blue\nvar n = 0\nn = n + 1\nb = 1000 / a + n");
        steps(TIMEOUT - 1);
        assertEquals(0, signal(0, BLUE));
        assertTrue(hasSignal(0, BLUE), "a program that waits sends the first values of its outputs");
        source(cables.get(0), 100);
        steps(3);
        assertTrue(device.run().fault().isEmpty(), "stopped by " + device.run().fault());
        assertEquals(11, signal(0, BLUE), "this is the first scan");
        assertEquals(0, changes);
    }

    @Test
    void aFaultIsReportedOnceAndStopsTheOutputs() throws ProgramException {
        SignalDevice source = source(cables.get(0), 100);
        ProgramDevice device = start("input a = white\noutput b = blue\nb = 1000 / a");
        steps(STEPS_TO_FIRST_OUTPUT);
        assertEquals(10, signal(0, BLUE));
        engine.removeDevice(source);
        source = source(cables.get(0), 0);
        steps(3);
        assertEquals(ProgramError.Kind.DIVISION_BY_ZERO, device.run().fault().orElseThrow().kind());
        assertFalse(hasSignal(0, BLUE));
        engine.removeDevice(source);
        source(cables.get(0), 100);
        steps(5);
        assertFalse(hasSignal(0, BLUE), "it stays off");
        assertEquals(1, changes);
    }

    @Test
    void pausesWithoutAnInputAndContinues() throws ProgramException {
        SignalDevice source = source(cables.get(0), 100);
        ProgramDevice device = start("input a = white\noutput b = blue\nvar n = 0\nn = n + 1\nb = a * 100 + n");
        steps(STEPS_TO_FIRST_OUTPUT);
        assertEquals(10_001, signal(0, BLUE));

        engine.removeDevice(source);
        steps(TIMEOUT);
        assertEquals(10_001 + TIMEOUT, signal(0, BLUE), "it uses the last value for a while");
        steps(1);
        assertEquals(10_002 + TIMEOUT, signal(0, BLUE));
        steps(1);
        assertFalse(hasSignal(0, BLUE));
        assertTrue(device.run().isPaused());
        assertTrue(device.run().isLost(0));
        assertEquals(1, changes);

        steps(1);
        assertTrue(engine.tick(1), "a paused program needs no work");
        steps(50);
        source(cables.get(1), 200);
        steps(3);
        assertEquals(20_000 + TIMEOUT + 3, signal(0, BLUE), "it continues where it was");
        assertFalse(device.run().isPaused());
        assertEquals(2, changes);
    }

    @Test
    void aShortGapIsNotNoticed() throws ProgramException {
        SignalDevice source = source(cables.get(0), 100);
        start("input a = white\noutput b = blue\nb = a");
        steps(STEPS_TO_FIRST_OUTPUT);
        engine.removeDevice(source);
        steps(TIMEOUT - 1);
        assertEquals(100, signal(0, BLUE));
        source(cables.get(0), 100);
        steps(TIMEOUT * 3);
        assertEquals(100, signal(0, BLUE));
        assertEquals(0, changes);
    }

    @Test
    void aProgramCanCheckForAMissingInput() throws ProgramException {
        SignalDevice source = source(cables.get(0), 100);
        ProgramDevice device = start("input a = white\noutput b = blue\nif missing a then b = a + 7 else b = a end");
        steps(STEPS_TO_FIRST_OUTPUT);
        assertEquals(100, signal(0, BLUE));
        engine.removeDevice(source);
        steps(TIMEOUT + 1);
        assertEquals(100, signal(0, BLUE));
        steps(1);
        assertEquals(7, signal(0, BLUE), "a missing input reads as 0");
        assertFalse(device.run().isPaused());
        source(cables.get(0), 0);
        steps(3);
        assertEquals(0, signal(0, BLUE), "0 is a signal");
        assertEquals(0, changes);
    }

    /** Programs from before this word existed have to keep working. */
    @Test
    void aVariableCanBeCalledMissing() throws ProgramException {
        ProgramRun run = Program.compile("""
            output out = blue
            var missing = 3
            missing = missing + 1
            if missing > 4 then
              out = missing
            end
            """).start();
        run.scan(input -> null);
        run.scan(input -> null);
        assertEquals(5, run.output(0).value());
        run = Program.compile("output out = blue\nvar missing = on\nif missing then out = 1 end").start();
        run.scan(input -> null);
        assertEquals(1, run.output(0).value());
    }

    @Test
    void aReturningInputDoesNotHideThatAnotherOneIsMissing() throws ProgramException {
        ProgramRun run = Program.compile("input a = white\ninput c = green\ninput never = red\noutput b = blue\n"
            + "if missing never then b = a + c else b = 7 end").start();
        scan(run, TIMEOUT + 1, 100, 30, null);
        assertEquals(130, run.output(0).value());
        scan(run, TIMEOUT + 1, null, null, null);
        assertTrue(run.isPaused());
        scan(run, 1, 200, null, null);
        assertEquals(230, run.output(0).value(), "c may still come back, but the program knows that the last one is missing");
        scan(run, TIMEOUT + 1, 200, null, null);
        assertTrue(run.isPaused());
    }

    private static void scan(ProgramRun run, int times, Integer... inputs) {
        for (int i = 0; i < times; i++) {
            run.scan(input -> inputs[input] == null ? null : new AnalogSignal(inputs[input]));
        }
    }

    /** Two controllers that send signals to each other, and one of them needs a sensor as well. */
    @Test
    void aLoopOfProgramsRecovers() throws ProgramException {
        SignalDevice sensor = source(cables.get(0), 5);
        ProgramDevice first = start("input sensor = white\ninput back = red\noutput there = green\nthere = back + sensor");
        ProgramDevice second = start("input there = green\noutput back = red\nback = there + 1");
        steps(TIMEOUT * 2);
        assertFalse(first.run().isPaused() || second.run().isPaused(), "they wait for each other from the beginning");

        engine.removeDevice(sensor);
        steps(TIMEOUT * 5);
        assertTrue(first.run().isPaused() && second.run().isPaused());
        assertFalse(hasSignal(0, RED) || hasSignal(0, GREEN));

        source(cables.get(0), 5);
        steps(TIMEOUT * 5);
        assertFalse(first.run().isPaused() || second.run().isPaused(), "they wait for each other after the repair");
        int before = signal(0, GREEN);
        steps(2);
        assertEquals(before + 6, signal(0, GREEN));
    }

    /** A signal that returns gives the others a second, but not more. */
    @Test
    void aProgramPausesAgainIfOnlyOneOfItsInputsReturns() throws ProgramException {
        ProgramDevice device = start("input a = white\ninput b = red\noutput c = blue\nc = a + b + 1");
        steps(TIMEOUT * 2);
        assertTrue(device.run().isPaused());
        source(cables.get(0), 5);
        steps(TIMEOUT);
        assertFalse(device.run().isPaused());
        assertEquals(0, signal(0, BLUE), "it cannot run without a value");
        steps(5);
        assertTrue(device.run().isPaused());
        steps(1);
        assertTrue(engine.tick(1), "nothing keeps it awake");
    }

    @Test
    void aMistakeInThisModStopsOnlyThisProgram() throws ProgramException {
        ProgramDevice device = start("output b = blue\nb = 7");
        List<RuntimeException> mistakes = new ArrayList<>();
        ProgramDevice broken = new ProgramDevice(engine, 0, cables, Program.compile("output a = red\na = 5").start(),
            () -> { throw new IllegalStateException(); }, mistakes::add);
        broken.failed(new IllegalStateException());
        assertEquals(1, mistakes.size());
        steps(STEPS_TO_FIRST_OUTPUT);
        assertEquals(7, signal(0, BLUE));
        assertTrue(device.run().isSending());
    }

    @Test
    void removingItLeavesTheCables() throws ProgramException {
        ProgramDevice device = start("output b = blue\nb = 7");
        steps(STEPS_TO_FIRST_OUTPUT);
        assertEquals(7, signal(0, BLUE));
        device.remove();
        source(cables.get(0), 300);
        steps(3);
        assertFalse(hasSignal(0, BLUE));
        assertEquals(300, signal(0, WHITE));
    }

    /** Programs that need no ports are allowed, although they do nothing visible. */
    @Test
    void runsWithoutInputsAndOutputs() throws ProgramException {
        ProgramDevice device = start("var n = 1\nif n < 3 then\nn = n + 1\nend");
        steps(STEPS_TO_FIRST_OUTPUT + 5);
        assertTrue(device.run().isSettled());
    }

    @Test
    void sleepsUntilAnInputChanges() throws ProgramException {
        SignalDevice source = source(cables.get(0), 50);
        for (int i = 0; i < 5; i++) {
            start("input a = white\noutput b = blue\nb = a");
        }
        steps(STEPS_TO_FIRST_OUTPUT + 1);
        // Less than the work of a single device, so five of them would need several ticks.
        assertTrue(engine.tick(3), "the devices are still busy");
        assertEquals(50, signal(0, BLUE));
        engine.removeDevice(source);
        source(cables.get(0), 100);
        steps(3);
        assertEquals(100, signal(0, BLUE));
    }

    /** The remainder is the only operation that can be much slower than the others. */
    @Test
    void slowOperationsCountAsMoreWork() throws ProgramException {
        int divide = start("var a = 9\n" + "a = a / 3\n".repeat(100)).work();
        int modulo = start("var a = 9\n" + "a = a mod 3\n".repeat(100)).work();
        assertTrue(modulo > 5 * divide, modulo + " and " + divide);
    }

    /** Many long programs slow the simulation down instead of making a tick long. */
    @Test
    void longProgramsShareTheWorkOfATick() throws ProgramException {
        String line = "n = n + 1\n";
        String longest = "var n = 0\n" + line.repeat((Program.MAX_LENGTH - 10) / line.length());
        Program program = Program.compile(longest);
        List<ProgramDevice> devices = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            devices.add(new ProgramDevice(engine, 0, cables, program.start(), () -> { }, error -> { throw error; }));
        }
        steps(1);
        int ticks = 1;
        while (!engine.tick(10_000)) {
            ticks++;
        }
        int expected = 100 * devices.getFirst().work() / 10_000;
        assertTrue(expected > 1 && ticks >= expected && ticks <= expected + 2,
            ticks + " ticks instead of about " + expected);
    }

    private ProgramDevice start(String source) throws ProgramException {
        return new ProgramDevice(engine, 0, cables, Program.compile(source).start(), () -> changes++, error -> { throw error; });
    }

    private SignalDevice source(SignalNode cable, int value) {
        SignalDevice device = engine.addDevice(ports -> ports.write(0, new AnalogSignal(value)), PortSpec.output(WHITE));
        engine.connect(device.port(0), cable);
        return device;
    }

    private int signal(int cable, int channel) {
        return cables.get(cable).signal(channel).value();
    }

    private boolean hasSignal(int cable, int channel) {
        return cables.get(cable).hasSignal(channel);
    }

    private void steps(int count) {
        for (int i = 0; i < count; i++) {
            while (!engine.tick(Integer.MAX_VALUE)) {
                // Not reached, because the limit is high enough for a whole step.
            }
        }
    }
}
