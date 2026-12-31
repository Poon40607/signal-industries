package dev.signalindustries.gametest;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.signal.LevelSignals;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Measures one dimension from its first event of a tick to its last one, and the part of {@link LevelSignals}. */
final class Stopwatch {
    private static final Logger LOGGER = LoggerFactory.getLogger(Stopwatch.class);
    private static final ResourceLocation BEFORE = SignalIndustries.id("test_before");
    private static final ResourceLocation AFTER = SignalIndustries.id("test_after");

    private final List<Long> ticks = new ArrayList<>();
    private final List<Long> signals = new ArrayList<>();
    private boolean running;
    private long start;
    private long signalsStart;

    Stopwatch(ServerLevel measured) {
        ServerTickEvents.START_WORLD_TICK.register(level -> {
            if (level == measured) {
                start = System.nanoTime();
            }
        });
        ServerTickEvents.END_WORLD_TICK.addPhaseOrdering(BEFORE, Event.DEFAULT_PHASE);
        ServerTickEvents.END_WORLD_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, AFTER);
        ServerTickEvents.END_WORLD_TICK.register(BEFORE, level -> {
            if (level == measured) {
                signalsStart = System.nanoTime();
            }
        });
        ServerTickEvents.END_WORLD_TICK.register(AFTER, level -> {
            if (level == measured && running) {
                long now = System.nanoTime();
                ticks.add(now - start);
                signals.add(now - signalsStart);
            }
        });
    }

    void start() {
        ticks.clear();
        signals.clear();
        running = true;
    }

    void stop(String what) {
        running = false;
        LOGGER.info("{}: whole dimension {}", what, describe(ticks));
        LOGGER.info("{}: signals only    {}", what, describe(signals));
    }

    private static String describe(List<Long> times) {
        long[] sorted = times.stream().mapToLong(time -> time).sorted().toArray();
        return String.format(Locale.ROOT, "%d ticks, average %.2f ms, median %.2f ms, 99%% %.2f ms, longest %.2f ms", sorted.length,
            Arrays.stream(sorted).average().orElseThrow() / 1e6, sorted[sorted.length / 2] / 1e6,
            sorted[sorted.length * 99 / 100] / 1e6, sorted[sorted.length - 1] / 1e6);
    }
}
