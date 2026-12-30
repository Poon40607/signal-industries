package dev.signalindustries.core.network;

import static dev.signalindustries.core.network.PortSpec.input;
import static dev.signalindustries.core.network.PortSpec.output;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SignalEngineTest {
    private static final int UNLIMITED = Integer.MAX_VALUE;

    private final SignalEngine engine = new SignalEngine();

    /** A source whose value the test can change. */
    private final class Source {
        private AnalogSignal value;
        private final SignalDevice device;

        Source(int channel, int value) {
            this.value = new AnalogSignal(value);
            device = engine.addDevice(ports -> ports.write(0, this.value), output(channel));
        }

        void set(int newValue) {
            value = new AnalogSignal(newValue);
            engine.wake(device);
        }

        SignalNode port() {
            return device.port(0);
        }
    }

    /** Records every value it is evaluated with. */
    private final class Probe {
        private final List<Integer> seen = new ArrayList<>();
        private final SignalDevice device;

        Probe(int channel) {
            device = engine.addDevice(ports -> seen.add(ports.read(0).value()), input(channel));
        }

        SignalNode port() {
            return device.port(0);
        }
    }

    @Test
    void aWrittenValueReachesTheWholeNetworkInTheNextStep() {
        Source source = new Source(0, 1234);
        SignalNode[] cable = cable(50);
        Probe probe = new Probe(0);
        engine.connect(source.port(), cable[0]);
        engine.connect(cable[49], probe.port());

        steps(1);
        assertNoSignal(cable[0], 0);
        steps(1);
        assertSignal(1234, cable[0], 0);
        assertSignal(1234, cable[49], 0);
        assertEquals(List.of(0, 1234), probe.seen);
    }

    @Test
    void devicesRunOnlyWhenAnInputChangesOrTheyAreWoken() {
        Source source = new Source(0, 10);
        Probe probe = new Probe(0);
        engine.connect(source.port(), probe.port());
        steps(20);
        assertEquals(List.of(0, 10), probe.seen);

        source.set(10);
        steps(5);
        assertEquals(List.of(0, 10), probe.seen);

        engine.wake(probe.device);
        steps(5);
        assertEquals(List.of(0, 10, 10), probe.seen);
    }

    /** Counters and edge detectors rely on this. */
    @Test
    void devicesDoNotRunWhenTheNetworkChangesButTheirInputDoesNot() {
        SignalNode cable = engine.addCable();
        Probe probe = new Probe(0);
        Source weak = new Source(0, 10);
        engine.connect(cable, probe.port());
        engine.connect(cable, weak.port());
        engine.connect(cable, new Source(0, 500).port());
        steps(3);

        weak.set(20);
        steps(3);
        engine.connect(cable, engine.addCable());
        steps(3);
        assertEquals(List.of(0, 500), probe.seen);
    }

    /** How a device polls something outside the engine, such as the light level. */
    @Test
    void aDeviceThatWakesItselfRunsOncePerStep() {
        SignalDevice[] self = new SignalDevice[1];
        int[] runs = {0};
        self[0] = engine.addDevice(ports -> {
            runs[0]++;
            engine.wake(self[0]);
        });
        steps(5);
        assertEquals(5, runs[0]);
    }

    @Test
    void channelsAreIndependent() {
        SignalNode cable = engine.addCable();
        for (int channel = 0; channel < SignalEngine.CHANNELS; channel++) {
            engine.connect(cable, new Source(channel, 100 + channel).port());
        }
        steps(2);
        for (int channel = 0; channel < SignalEngine.CHANNELS; channel++) {
            assertSignal(100 + channel, cable, channel);
        }
    }

    @Test
    void theStrongestOutputWinsAndTheNextTakesOver() {
        SignalNode cable = engine.addCable();
        Source weak = new Source(0, 100);
        Source strong = new Source(0, 900);
        engine.connect(cable, weak.port());
        engine.connect(cable, strong.port());
        steps(2);
        assertSignal(900, cable, 0);

        engine.removeDevice(strong.device);
        steps(1);
        assertSignal(100, cable, 0);

        weak.set(0);
        steps(2);
        assertSignal(0, cable, 0);
    }

    @Test
    void valuesFollowSplitsAndMerges() {
        Source source = new Source(0, 500);
        SignalNode[] cable = cable(3);
        Probe probe = new Probe(0);
        engine.connect(source.port(), cable[0]);
        engine.connect(cable[2], probe.port());
        steps(2);

        engine.removeCable(cable[1]);
        steps(1);
        assertSignal(500, cable[0], 0);
        assertNoSignal(cable[2], 0);

        SignalNode repair = engine.addCable();
        engine.connect(cable[0], repair);
        engine.connect(repair, cable[2]);
        steps(1);
        assertSignal(500, cable[2], 0);
        assertEquals(List.of(0, 500, 0, 500), probe.seen);
    }

    @Test
    void cableLoopsDoNotKeepASignalAlive() {
        SignalNode[] ring = cable(8);
        engine.connect(ring[7], ring[0]);
        Source source = new Source(0, 700);
        engine.connect(source.port(), ring[0]);
        steps(2);
        assertSignal(700, ring[4], 0);

        engine.removeDevice(source.device);
        steps(1);
        assertNoSignal(ring[4], 0);
    }

    @Test
    void eachDeviceDelaysTheSignalByOneStep() {
        Source source = new Source(0, 0);
        SignalNode previous = source.port();
        for (int i = 0; i < 5; i++) {
            SignalDevice repeater = engine.addDevice(ports -> ports.write(1, ports.read(0)), input(0), output(0));
            engine.connect(previous, repeater.port(0));
            previous = repeater.port(1);
        }
        steps(3);
        source.set(42);
        steps(6);
        assertSignal(0, previous, 0);
        steps(1);
        assertSignal(42, previous, 0);
    }

    @Test
    void anInverterFeedingItselfTogglesEveryStep() {
        SignalNode cable = engine.addCable();
        SignalDevice inverter = engine.addDevice(
            ports -> ports.write(1, AnalogSignal.digital(!ports.read(0).isOn())), input(0), output(0));
        engine.connect(cable, inverter.port(0));
        engine.connect(cable, inverter.port(1));

        List<Boolean> trace = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            steps(1);
            trace.add(cable.signal(0).isOn());
        }
        assertEquals(List.of(false, true, false, true, false, true), trace);
    }

    @Test
    void aDeviceLoopRemembersAPulse() {
        SignalNode set = engine.addCable();
        SignalNode memory = engine.addCable();
        Source button = new Source(0, 0);
        SignalDevice or = engine.addDevice(
            ports -> ports.write(2, ports.read(0).max(ports.read(1))), input(0), input(0), output(0));
        engine.connect(button.port(), set);
        engine.connect(set, or.port(0));
        engine.connect(memory, or.port(1));
        engine.connect(memory, or.port(2));

        steps(3);
        assertSignal(0, memory, 0);
        button.set(65_535);
        steps(1);
        button.set(0);
        steps(10);
        assertSignal(0, set, 0);
        assertSignal(65_535, memory, 0);
    }

    @Test
    void aLargeStepIsSpreadOverSeveralTicks() {
        SignalNode[] cable = cable(1000);
        Source source = new Source(0, 300);
        engine.connect(cable[0], source.port());

        int ticks = 1;
        while (!engine.tick(100)) {
            ticks++;
        }
        // 2000 edits, then about 1000 nodes with 2000 connection ends and as many seeds.
        assertTrue(ticks >= 50 && ticks <= 80, "took " + ticks + " ticks");
        steps(1);
        assertSignal(300, cable[999], 0);
    }

    @Test
    void editsDuringAStepWaitForTheNextStep() {
        SignalNode[] cable = cable(10);
        Source source = new Source(0, 300);
        engine.connect(cable[0], source.port());
        assertFalse(engine.tick(15));

        engine.disconnect(cable[4], cable[5]);
        finishStep();
        assertEquals(cable[0].network(), cable[9].network());

        finishStep();
        assertSignal(300, cable[4], 0);
        assertNoSignal(cable[5], 0);
    }

    @Test
    void aDeviceRemovedDuringAStepIsNotEvaluatedAgain() {
        Probe first = new Probe(0);
        Probe second = new Probe(0);
        while (first.seen.isEmpty()) {
            assertFalse(engine.tick(1));
        }
        engine.removeDevice(second.device);
        finishStep();
        steps(2);
        assertEquals(List.of(), second.seen);
    }

    @Test
    void aDeviceWithAMistakeStopsAndTheOthersGoOn() {
        int[] evaluations = {0};
        List<String> errors = new ArrayList<>();
        SignalDevice faulty = engine.addDevice(new DeviceLogic() {
            @Override
            public void evaluate(Ports ports) {
                ports.write(0, new AnalogSignal(111));
                evaluations[0]++;
                if (evaluations[0] == 2) {
                    throw new IllegalStateException("mistake");
                }
            }

            @Override
            public void failed(RuntimeException error) {
                errors.add(error.getMessage());
            }
        }, output(0));
        Source healthy = new Source(1, 222);
        SignalNode cable = engine.addCable();
        engine.connect(cable, faulty.port(0));
        engine.connect(cable, healthy.port());
        steps(2);
        assertSignal(111, cable, 0);

        engine.wake(faulty);
        steps(2);
        assertEquals(List.of("mistake"), errors);
        assertNoSignal(cable, 0);
        assertSignal(222, cable, 1);

        engine.wake(faulty);
        steps(2);
        assertEquals(2, evaluations[0]);
        engine.removeDevice(faulty);
        steps(1);
    }

    @Test
    void anErrorThatNobodyHandlesReachesTheCallerAndLeavesTheEngineUsable() {
        SignalNode cable = engine.addCable();
        engine.connect(cable, engine.addDevice(ports -> {
            throw new IllegalStateException("mistake");
        }, output(0)).port(0));
        engine.connect(cable, new Source(1, 222).port());

        assertThrows(IllegalStateException.class, () -> engine.tick(UNLIMITED));
        steps(2);
        assertNoSignal(cable, 0);
        assertSignal(222, cable, 1);
    }

    @Test
    void noSignalIsNotZero() {
        SignalNode[] cable = cable(3);
        List<String> seen = new ArrayList<>();
        SignalDevice probe = engine.addDevice(
            ports -> seen.add(ports.hasSignal(0) + " " + ports.read(0).value()), input(0));
        engine.connect(cable[2], probe.port(0));
        steps(2);
        assertNoSignal(cable[0], 0);

        Source source = new Source(0, 0);
        engine.connect(source.port(), cable[0]);
        steps(2);
        assertSignal(0, cable[2], 0);
        assertNoSignal(cable[2], 1);

        engine.removeCable(cable[1]);
        steps(1);
        assertSignal(0, cable[0], 0);
        assertNoSignal(cable[2], 0);
        assertEquals(List.of("false 0", "true 0", "false 0"), seen);
    }

    @Test
    void anOutputCanStopAndLeavesTheOthers() {
        SignalNode cable = engine.addCable();
        boolean[] sends = {false};
        SignalDevice device = engine.addDevice(ports -> {
            if (sends[0]) {
                ports.write(0, new AnalogSignal(900));
            } else {
                ports.stop(0);
            }
        }, output(0));
        Source weak = new Source(0, 100);
        engine.connect(cable, device.port(0));
        steps(2);
        assertNoSignal(cable, 0);

        sends[0] = true;
        engine.wake(device);
        steps(2);
        assertSignal(900, cable, 0);

        engine.connect(cable, weak.port());
        sends[0] = false;
        engine.wake(device);
        steps(1);
        assertSignal(900, cable, 0);
        steps(1);
        assertSignal(100, cable, 0);

        engine.removeDevice(weak.device);
        steps(1);
        assertNoSignal(cable, 0);
    }

    @Test
    void rejectsInvalidUse() {
        SignalNode cable = engine.addCable();
        SignalNode removed = engine.addCable();
        engine.removeCable(removed);
        SignalNode foreign = new SignalEngine().addCable();
        Source source = new Source(0, 1);

        assertThrows(IllegalArgumentException.class, () -> engine.connect(cable, cable));
        assertThrows(IllegalArgumentException.class, () -> engine.connect(cable, removed));
        assertThrows(IllegalArgumentException.class, () -> engine.connect(cable, foreign));
        assertThrows(IllegalArgumentException.class, () -> engine.removeCable(removed));
        assertThrows(IllegalArgumentException.class, () -> engine.removeCable(source.port()));
        assertThrows(IllegalArgumentException.class, () -> engine.tick(0));
        assertThrows(IndexOutOfBoundsException.class, () -> input(16));
        assertThrows(IndexOutOfBoundsException.class, () -> cable.signal(-1));

        engine.addDevice(ports -> ports.read(0), output(0));
        assertThrows(IllegalArgumentException.class, () -> engine.tick(UNLIMITED));
        engine.addDevice(ports -> engine.tick(1), output(0));
        assertThrows(IllegalStateException.class, () -> {
            finishStep();
            finishStep();
        });
    }

    @Test
    void theWorkOfADeviceCountsTowardsTheLimit() {
        int[] evaluations = {0};
        DeviceLogic logic = new DeviceLogic() {
            @Override
            public void evaluate(Ports ports) {
                evaluations[0]++;
            }

            @Override
            public int work() {
                return 1000;
            }
        };
        List<SignalDevice> devices = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            devices.add(engine.addDevice(logic, output(0)));
        }
        finishStep();
        evaluations[0] = 0;
        devices.forEach(engine::wake);

        List<Integer> afterEachTick = new ArrayList<>();
        boolean done;
        do {
            done = engine.tick(2500);
            afterEachTick.add(evaluations[0]);
        } while (!done);
        assertEquals(List.of(3, 6, 9, 10), afterEachTick);
    }

    @Test
    void aDeviceCanWakeItselfForTheNextStep() {
        int[] evaluations = {0};
        SignalDevice[] device = new SignalDevice[1];
        device[0] = engine.addDevice(ports -> {
            evaluations[0]++;
            if (evaluations[0] < 4) {
                engine.wake(device[0]);
            }
        }, input(0));
        for (int expected : new int[] {1, 2, 3, 4, 4}) {
            finishStep();
            assertEquals(expected, evaluations[0]);
        }
    }

    private SignalNode[] cable(int length) {
        SignalNode[] nodes = new SignalNode[length];
        for (int i = 0; i < length; i++) {
            nodes[i] = engine.addCable();
            if (i > 0) {
                engine.connect(nodes[i - 1], nodes[i]);
            }
        }
        return nodes;
    }

    private void steps(int count) {
        for (int i = 0; i < count; i++) {
            finishStep();
        }
    }

    private void finishStep() {
        assertTrue(engine.tick(UNLIMITED));
    }

    private static void assertSignal(int expected, SignalNode node, int channel) {
        assertTrue(node.hasSignal(channel), "expected a signal");
        assertEquals(expected, node.signal(channel).value());
    }

    private static void assertNoSignal(SignalNode node, int channel) {
        assertFalse(node.hasSignal(channel), "expected no signal");
        assertEquals(0, node.signal(channel).value());
    }
}
