package dev.signalindustries.benchmark;

import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.network.SignalNode;
import dev.signalindustries.core.plc.Program;
import dev.signalindustries.core.plc.ProgramDevice;
import dev.signalindustries.core.plc.ProgramException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Measures how long programs of controllers take, compared with the work that the engine counts for
 * them. Start it with {@code gradlew programBenchmark}. Past results are in
 * docs/benchmarks/signal-engine.md.
 *
 * <p>Each program runs in many controllers of one engine, which have six cables each, like the block.
 * None of the programs ever settles.
 */
public final class ProgramBenchmark {
    private static final int WORK_PER_TICK = 10_000;
    private static final int SIDES = 6;
    /** For the warm-up and again for the measurement. */
    private static final long NANOS = TimeUnit.MILLISECONDS.toNanos(1500);

    private ProgramBenchmark() {
    }

    public static void main(String[] args) throws ProgramException {
        System.out.printf("%s, Java %s, %s, %d processors; at most %d units of work per tick%n%n",
            System.getProperty("java.vm.name"), System.getProperty("java.version"), System.getProperty("os.name"),
            Runtime.getRuntime().availableProcessors(), WORK_PER_TICK);
        System.out.printf("%-22s %6s %6s %11s %6s %11s %11s %11s %11s %8s %11s%n", "program", "chars", "size", "controllers",
            "ticks", "step us", "tick p50", "tick p99", "max tick", "ns/unit", "compile us");
        // Twice, because the order influences what the JIT compiler does.
        for (int round = 0; round < 2; round++) {
            for (Map.Entry<String, String> entry : programs().entrySet()) {
                for (int controllers : new int[] {1, 100, 1000}) {
                    measure(entry.getKey(), entry.getValue(), controllers);
                }
            }
            System.out.println();
        }
    }

    private static Map<String, String> programs() {
        Map<String, String> programs = new LinkedHashMap<>();
        programs.put("typical", """
            input  level = white
            input  start = red
            output pump  = blue
            output lamp  = green
            var    phase = 0

            timer   full  = level > 60000 for 3 s
            counter fills = full reset start

            phase = (phase + 1) mod 40
            lamp  = phase < 20
            if full or fills >= 10 then
              pump = off
            elseif level < 20000 then
              pump = on
            else
              pump = level / 2 + 1000
            end
            """);
        programs.put("longest, sums", longest("var a = 0\nvar b = 1\n", "a=a+b\n", "a=a-b\nb=0-b\n"));
        programs.put("longest, conditions", longest("var a = 0\nvar s = on\n", "s=not s and a<9\n", "a=a+1\n"));
        programs.put("longest, short lines", longest("var a = 0\nvar s = on\n", "a=1\n", "s=not s\n"));
        // The largest number that can be written, so that the processor needs many steps for the remainder.
        programs.put("longest, mod", longest("var a = 0\nvar b = 1\nvar c = 1\n" + "c=c*1000000000\n".repeat(33),
            "a=c mod 3\n", "b=0-b\nc=1\n"));
        programs.put("most names, pid", mostNames("pid", "=a to b gain b every 1 tick integral 1 s derivative 1 s\n"));
        programs.put("most names, filter", mostNames("filter", "=a over 1 s\n"));
        return programs;
    }

    /** These statements need a name each, so a program can have only a limited number of them. */
    private static String mostNames(String statement, String rest) {
        StringBuilder source = new StringBuilder("var a = 1\nvar b = 2\n");
        for (int i = source.toString().split("\n").length; i < Program.MAX_NAMES; i++) {
            source.append(statement).append(" x").append(i).append(rest);
        }
        return source.append("a=0-a\n").toString();
    }

    private static String longest(String start, String line, String end) {
        return start + line.repeat((Program.MAX_LENGTH - start.length() - end.length()) / line.length()) + end;
    }

    private static void measure(String name, String source, int controllers) throws ProgramException {
        SignalEngine engine = new SignalEngine();
        Program program = Program.compile(source);
        List<ProgramDevice> devices = new ArrayList<>();
        for (int i = 0; i < controllers; i++) {
            List<SignalNode> cables = new ArrayList<>();
            for (int side = 0; side < SIDES; side++) {
                cables.add(engine.addCable(i / 64));
            }
            devices.add(new ProgramDevice(engine, i / 64, cables, program, () -> { }));
        }
        for (int step = 0; step < ProgramDevice.START_DELAY + 2; step++) {
            step(engine, new ArrayList<>());
        }
        run(engine);
        List<long[]> steps = run(engine);
        devices.forEach(device -> {
            if (device.run().fault().isPresent() || device.run().isSettled()) {
                throw new IllegalStateException(name + " does not run: " + device.run().fault());
            }
        });

        long[] nanos = steps.stream().mapToLong(ticks -> Arrays.stream(ticks).sum()).sorted().toArray();
        long[] ticks = steps.stream().flatMapToLong(Arrays::stream).sorted().toArray();
        double step = nanos[nanos.length / 2];
        // One unit for the device and one for each port, as SignalEngine counts them.
        int ports = SIDES * (program.inputs().size() + program.outputs().size());
        long work = (long) controllers * (1 + ports + devices.getFirst().work());
        System.out.printf(Locale.ROOT, "%-22s %6d %6d %11d %6d %11.1f %11.1f %11.1f %11.1f %8.1f %11.1f%n", name,
            source.length(), program.size(), controllers, steps.getLast().length, step / 1e3, ticks[ticks.length / 2] / 1e3,
            ticks[(int) (ticks.length * 0.99)] / 1e3, ticks[ticks.length - 1] / 1e3, step / work, compile(source) / 1e3);
    }

    /** The times of the ticks of each step. */
    private static List<long[]> run(SignalEngine engine) {
        List<long[]> steps = new ArrayList<>();
        long start = System.nanoTime();
        while (System.nanoTime() - start < NANOS / 3) {
            step(engine, steps);
        }
        return steps;
    }

    private static void step(SignalEngine engine, List<long[]> steps) {
        long[] ticks = new long[1];
        for (int tick = 0; ; tick++) {
            long start = System.nanoTime();
            boolean done = engine.tick(WORK_PER_TICK);
            ticks = Arrays.copyOf(ticks, tick + 1);
            ticks[tick] = System.nanoTime() - start;
            if (done) {
                steps.add(ticks);
                return;
            }
        }
    }

    /** The median of a few runs after a short warm-up. */
    private static double compile(String source) throws ProgramException {
        long[] nanos = new long[200];
        for (int i = 0; i < nanos.length; i++) {
            long start = System.nanoTime();
            Program.compile(source);
            nanos[i] = System.nanoTime() - start;
        }
        long[] last = Arrays.copyOfRange(nanos, nanos.length / 2, nanos.length);
        Arrays.sort(last);
        return last[last.length / 2];
    }
}
