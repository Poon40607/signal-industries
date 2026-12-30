package dev.signalindustries.core.plc;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    /** The signals of a scan reach the cables in the step after it. */
    private static final int STEPS_TO_FIRST_OUTPUT = ProgramDevice.START_DELAY + 2;

    private final SignalEngine engine = new SignalEngine();
    private final List<SignalNode> cables = List.of(engine.addCable(), engine.addCable());
    private int faults;

    @Test
    void readsTheStrongestCableAndWritesToAll() throws ProgramException {
        source(cables.get(0), 300);
        source(cables.get(1), 500);
        start("input a = white\noutput b = blue\nb = a + 1");
        steps(STEPS_TO_FIRST_OUTPUT);
        assertEquals(501, signal(0, BLUE));
        assertEquals(501, signal(1, BLUE));
        assertEquals(300, signal(0, WHITE), "the cables stay separate");
    }

    @Test
    void startsLateEnoughForItsInputs() throws ProgramException {
        ProgramDevice device = start("input a = white\noutput b = blue\nvar n = 0\nn = n + 1\nb = 1000 / a + n");
        // The input arrives just before the first scan.
        steps(ProgramDevice.START_DELAY - 1);
        source(cables.get(0), 100);
        steps(STEPS_TO_FIRST_OUTPUT - ProgramDevice.START_DELAY + 1);
        assertTrue(device.run().fault().isEmpty(), "stopped by " + device.run().fault());
        assertEquals(11, signal(0, BLUE), "this is the first scan");
    }

    @Test
    void aFaultIsReportedOnceAndTurnsTheOutputsOff() throws ProgramException {
        SignalDevice source = source(cables.get(0), 100);
        ProgramDevice device = start("input a = white\noutput b = blue\nb = 1000 / a");
        steps(STEPS_TO_FIRST_OUTPUT);
        assertEquals(10, signal(0, BLUE));
        engine.removeDevice(source);
        steps(3);
        assertEquals(ProgramError.Kind.DIVISION_BY_ZERO, device.run().fault().orElseThrow().kind());
        assertEquals(0, signal(0, BLUE));
        source(cables.get(0), 100);
        steps(5);
        assertEquals(0, signal(0, BLUE), "it stays off");
        assertEquals(1, faults);
    }

    @Test
    void removingItLeavesTheCables() throws ProgramException {
        ProgramDevice device = start("output b = blue\nb = 7");
        steps(STEPS_TO_FIRST_OUTPUT);
        assertEquals(7, signal(0, BLUE));
        device.remove();
        source(cables.get(0), 300);
        steps(3);
        assertEquals(0, signal(0, BLUE));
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
        for (int i = 0; i < 5; i++) {
            start("input a = white\noutput b = blue\nb = a");
        }
        steps(STEPS_TO_FIRST_OUTPUT + 1);
        // Less than the work of a single device, so five of them would need several ticks.
        assertTrue(engine.tick(3), "the devices are still busy");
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
            devices.add(new ProgramDevice(engine, 0, cables, program, () -> { }));
        }
        steps(ProgramDevice.START_DELAY + 1);
        int ticks = 1;
        while (!engine.tick(10_000)) {
            ticks++;
        }
        int expected = 100 * devices.getFirst().work() / 10_000;
        assertTrue(expected > 1 && ticks >= expected && ticks <= expected + 2,
            ticks + " ticks instead of about " + expected);
    }

    private ProgramDevice start(String source) throws ProgramException {
        return new ProgramDevice(engine, 0, cables, Program.compile(source), () -> faults++);
    }

    private SignalDevice source(SignalNode cable, int value) {
        SignalDevice device = engine.addDevice(ports -> ports.write(0, new AnalogSignal(value)), PortSpec.output(WHITE));
        engine.connect(device.port(0), cable);
        return device;
    }

    private int signal(int cable, int channel) {
        return cables.get(cable).signal(channel).value();
    }

    private void steps(int count) {
        for (int i = 0; i < count; i++) {
            while (!engine.tick(Integer.MAX_VALUE)) {
                // Not reached, because the limit is high enough for a whole step.
            }
        }
    }
}
