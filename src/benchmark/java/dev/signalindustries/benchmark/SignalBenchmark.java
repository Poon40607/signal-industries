package dev.signalindustries.benchmark;

import com.sun.management.ThreadMXBean;
import dev.signalindustries.benchmark.FactoryLayout.Block;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.network.SignalNode;
import java.io.BufferedReader;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Measures how long the engine needs when a player changes a large factory. Start it with
 * {@code gradlew signalBenchmark}. The scenarios and past results are in
 * docs/benchmarks/signal-engine.md.
 *
 * <p>Every measurement runs in several fresh JVMs, because the JIT compiler does not reach the same
 * result each time. After every operation the signals are compared with values calculated without
 * the engine, so a fast but wrong engine cannot produce a result.
 */
public final class SignalBenchmark {
    /** The limit that the mod uses in a world, see LevelSignals. */
    private static final int WORK_PER_TICK = 10_000;
    private static final int[] CABLES = {1_000, 10_000, 100_000};
    private static final int CABLES_PER_DEVICE = 20;

    private static final int FORKS = 5;
    /** For the warm-up and again for the measurement. */
    private static final long CHANGES_NANOS = TimeUnit.MILLISECONDS.toNanos(1200);
    private static final long LOADING_NANOS = TimeUnit.MILLISECONDS.toNanos(400);

    private static final ThreadMXBean THREADS = (ThreadMXBean) ManagementFactory.getThreadMXBean();

    /** @param longestTick of the ticks that the step was spread over */
    private record Sample(int ticks, long nanos, long longestTick, long bytes) {
    }

    private SignalBenchmark() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        if (args.length > 0) {
            measure(Integer.parseInt(args[0]));
            return;
        }
        System.out.printf("%s, Java %s, %s %s, %s, %d processors%n", System.getProperty("java.vm.name"),
            System.getProperty("java.version"), System.getProperty("os.name"), System.getProperty("os.version"),
            System.getenv().getOrDefault("PROCESSOR_IDENTIFIER", System.getProperty("os.arch")),
            Runtime.getRuntime().availableProcessors());
        System.out.printf("%d JVMs per size, one after the other; at most %d units of work per tick%n%n",
            FORKS, WORK_PER_TICK);
        System.out.printf("%8s  %-24s %8s %6s %10s %10s %10s %12s %10s%n", "cables", "operation", "samples",
            "ticks", "median us", "p99 us", "max us", "max tick us", "KB");
        for (int cables : CABLES) {
            report(cables);
        }
    }

    private static void report(int cables) throws IOException, InterruptedException {
        Map<String, List<Sample>> samples = new LinkedHashMap<>();
        for (int fork = 0; fork < FORKS; fork++) {
            Process process = new ProcessBuilder(ProcessHandle.current().info().command().orElseThrow(),
                "-Xms1g", "-Xmx1g", "-cp", System.getProperty("java.class.path"),
                SignalBenchmark.class.getName(), String.valueOf(cables))
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
            try (BufferedReader output = process.inputReader()) {
                for (String line = output.readLine(); line != null; line = output.readLine()) {
                    String[] parts = line.split(";");
                    samples.computeIfAbsent(parts[0], key -> new ArrayList<>()).add(new Sample(
                        Integer.parseInt(parts[1]), Long.parseLong(parts[2]), Long.parseLong(parts[3]),
                        Long.parseLong(parts[4])));
                }
            }
            if (process.waitFor() != 0) {
                throw new IllegalStateException("A measurement failed; see the error above");
            }
        }
        samples.forEach((operation, list) -> {
            long[] nanos = list.stream().mapToLong(Sample::nanos).sorted().toArray();
            long[] bytes = list.stream().mapToLong(Sample::bytes).sorted().toArray();
            System.out.printf(Locale.ROOT, "%8d  %-24s %8d %6d %10.1f %10.1f %10.1f %12.1f %10.1f%n", cables, operation,
                nanos.length, list.stream().mapToInt(Sample::ticks).max().orElseThrow(), nanos[nanos.length / 2] / 1e3,
                nanos[nanos.length * 99 / 100] / 1e3, nanos[nanos.length - 1] / 1e3,
                list.stream().mapToLong(Sample::longestTick).max().orElseThrow() / 1e3, bytes[bytes.length / 2] / 1024.0);
        });
    }

    /** Runs in a fresh JVM. */
    private static void measure(int cables) {
        Scenario scenario = new Scenario(cables);
        repeat(scenario::change, CHANGES_NANOS);
        scenario.samples.clear();
        repeat(scenario::change, CHANGES_NANOS);
        // Afterwards, because a second factory pushes the first one out of the processor's caches.
        repeat(scenario::load, LOADING_NANOS);
        scenario.samples.remove(Scenario.LOADING);
        repeat(scenario::load, LOADING_NANOS);
        StringBuilder result = new StringBuilder();
        scenario.samples.forEach((operation, list) -> list.forEach(s -> result.append(operation).append(';')
            .append(s.ticks).append(';').append(s.nanos).append(';').append(s.longestTick).append(';')
            .append(s.bytes).append('\n')));
        System.out.print(result);
    }

    private static void repeat(Runnable operation, long nanos) {
        long start = System.nanoTime();
        do {
            operation.run();
        } while (System.nanoTime() - start < nanos);
    }

    /** One factory whose feedback loops never stop. Each change is undone by the next one. */
    private static final class Scenario {
        static final String LOADING = "load the whole factory";

        final Map<String, List<Sample>> samples = new LinkedHashMap<>();
        private final SignalEngine engine = new SignalEngine();
        private final Factory factory;
        private final List<Block> blocks;
        private final Block center;
        /** A cable in the middle of a rib that is part of a cable loop, so removing it splits nothing. */
        private final Block inLoop;
        /** The chunk east of the center. It contains part of a trunk, so unloading it cuts off an arm. */
        private final List<Block> chunk;
        private final int[] all;
        private final int[][] byArm = new int[FactoryLayout.ARMS][];
        /** One cable per arm, far from the center. */
        private final Block[] far = new Block[FactoryLayout.ARMS];

        Scenario(int cables) {
            FactoryLayout layout = new FactoryLayout(cables, cables / CABLES_PER_DEVICE);
            blocks = layout.blocks();
            factory = new Factory(engine, blocks);
            center = layout.center();
            inLoop = blocks.stream().filter(b -> b.x() == 12 && b.z() == 4).findFirst().orElseThrow();
            chunk = factory.chunk(1, 0);
            all = strongest(blocks, FactoryLayout.CENTER);
            for (int arm = 0; arm < byArm.length; arm++) {
                byArm[arm] = strongest(blocks, arm);
            }
            for (Block block : blocks.subList(0, cables)) {
                if (block != center) {
                    far[block.arm()] = block;
                }
            }
            finishStep(engine);
            finishStep(engine);
            check(factory, false);
        }

        private static int[] strongest(List<Block> blocks, int arm) {
            int[] values = new int[Factory.DATA_CHANNELS];
            Arrays.setAll(values, channel -> Factory.strongestSource(blocks, channel,
                block -> arm == FactoryLayout.CENTER || block.arm() == arm));
            return values;
        }

        void change() {
            time("no change", engine, () -> { });
            time("split into 4", engine, () -> factory.remove(center));
            check(factory, true);
            time("no change while split", engine, () -> { });
            time("repair", engine, () -> factory.place(center));
            check(factory, false);
            time("cut a cable loop", engine, () -> factory.remove(inLoop));
            check(factory, false);
            factory.place(inLoop);
            finishStep(engine);
            time("unload a chunk", engine, () -> chunk.forEach(factory::remove));
            time("load a chunk", engine, () -> chunk.forEach(factory::place));
            finishStep(engine);
            check(factory, false);
        }

        void load() {
            SignalEngine empty = new SignalEngine();
            Factory[] loaded = new Factory[1];
            time(LOADING, empty, () -> loaded[0] = new Factory(empty, blocks));
            finishStep(empty);
            check(loaded[0], false);
        }

        private void time(String operation, SignalEngine engine, Runnable change) {
            long bytes = THREADS.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            change.run();
            long before = System.nanoTime();
            long longest = 0;
            int ticks = 0;
            boolean done;
            do {
                done = engine.tick(WORK_PER_TICK);
                long now = System.nanoTime();
                longest = Math.max(longest, now - before);
                before = now;
                ticks++;
            } while (!done);
            samples.computeIfAbsent(operation, key -> new ArrayList<>()).add(new Sample(ticks, before - start, longest,
                THREADS.getCurrentThreadAllocatedBytes() - bytes));
        }

        private static void finishStep(SignalEngine engine) {
            while (!engine.tick(WORK_PER_TICK)) {
                // The step continues in the next tick.
            }
        }

        private void check(Factory factory, boolean split) {
            for (Block block : far) {
                SignalNode node = factory.nodes(block).getFirst();
                int[] expected = split ? byArm[block.arm()] : all;
                for (int channel = 0; channel < Factory.DATA_CHANNELS; channel++) {
                    if (node.signal(channel).value() != expected[channel]) {
                        throw new IllegalStateException("Wrong signal at " + block + ", channel " + channel);
                    }
                }
            }
        }
    }
}
