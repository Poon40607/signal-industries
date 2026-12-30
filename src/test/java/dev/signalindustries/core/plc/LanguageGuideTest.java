package dev.signalindustries.core.plc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.core.signal.ReceivedSignal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** The examples in docs/plc-language.md must work, because players copy them. */
class LanguageGuideTest {
    private static final Pattern EXAMPLE = Pattern.compile("```plc\\R(.*?)```", Pattern.DOTALL);

    private final List<ProgramRun> examples;

    LanguageGuideTest() throws IOException, ProgramException {
        String guide = Files.readString(Path.of("docs/plc-language.md"));
        List<String> sources = EXAMPLE.matcher(guide).results().map((MatchResult match) -> match.group(1)).toList();
        assertEquals(7, sources.size());
        examples = new ArrayList<>();
        for (String source : sources) {
            examples.add(Program.compile(source).start());
        }
    }

    @Test
    void keepsATankBetweenTwoLevels() {
        ProgramRun run = examples.get(0);
        assertEquals(65_535, output(run, 0, 0));
        assertEquals(65_535, output(run, 0, 30_000));
        assertEquals(0, output(run, 0, 40_001));
        assertEquals(0, output(run, 0, 30_000));
    }

    @Test
    void holdsATankAtOneLevel() {
        assertEquals(40_000, levelAfterFourMinutes(examples.get(1)), 50);
    }

    @Test
    void switchesOnALampWhenTheLevelIsMissing() {
        ProgramRun run = examples.get(2);
        assertEquals(65_535, output(run, 0, 30_000), "pump");
        for (int tick = 0; tick < ReceivedSignal.TIMEOUT; tick++) {
            run.scan(input -> null);
            assertEquals(65_535, run.output(0).value(), "pump after " + tick + " ticks without a signal");
        }
        run.scan(input -> null);
        assertTrue(run.isSending(), "the program has paused");
        assertEquals(0, run.output(0).value(), "pump without a signal");
        assertEquals(65_535, run.output(1).value(), "alarm without a signal");
        assertEquals(65_535, output(run, 0, 30_000), "pump with the signal again");
        assertEquals(0, output(run, 1, 30_000), "alarm with the signal again");
    }

    @Test
    void blinksOncePerSecond() {
        ProgramRun run = examples.get(3);
        for (int tick = 1; tick <= 60; tick++) {
            assertEquals(tick % 20 < 10 ? 65_535 : 0, output(run, 0), "tick " + tick);
        }
    }

    @Test
    void aButtonSwitchesOnAndOff() {
        ProgramRun run = examples.get(4);
        assertEquals(65_535, output(run, 0, 65_535));
        assertEquals(65_535, output(run, 0, 65_535));
        assertEquals(65_535, output(run, 0, 0));
        assertEquals(0, output(run, 0, 65_535));
        assertEquals(0, output(run, 0, 0));
    }

    @Test
    void raisesAnAlarmWhenThePumpRunsForTooLong() {
        ProgramRun run = examples.get(5);
        int ticks = 0;
        while (output(run, 1, 1000, 0) == 0) {
            ticks++;
            assertTrue(ticks < 2000, "there was no alarm");
        }
        // The timer sees the output of the scan before.
        assertEquals(20 * 60 + 1, ticks);
        assertEquals(0, output(run, 0, 1000, 0), "pump");
        assertEquals(65_535, output(run, 0, 1000, 65_535), "pump after a reset");
        assertEquals(0, output(run, 1, 1000, 0), "alarm after a reset");
    }

    @Test
    void holdsTheWantedLevelWhileTheSwitchIsOn() {
        ProgramRun run = examples.get(6);
        assertEquals(0, output(run, 0, 0, 25_000, 0));
        assertEquals(25_000, levelAfterFourMinutes(run, 25_000, 65_535), 50);
        assertTrue(output(run, 0, 25_000, 25_000, 65_535) > 0);
        assertEquals(0, output(run, 0, 0, 25_000, 0));
    }

    /**
     * A pump that needs 16 seconds to fill the tank, while 40% of what it can move is taken.
     *
     * @param others the inputs after the level
     */
    private static double levelAfterFourMinutes(ProgramRun run, int... others) {
        double level = 0;
        for (int tick = 0; tick < 4 * 60 * 20; tick++) {
            int[] inputs = IntStream.concat(IntStream.of((int) level), IntStream.of(others)).toArray();
            level = Math.clamp(level + (output(run, 0, inputs) - 0.4 * 65_535) / (16 * 20), 0, 65_535);
        }
        return level;
    }

    private static int output(ProgramRun run, int output, int... inputs) {
        run.scan(i -> new AnalogSignal(inputs[i]));
        assertTrue(run.fault().isEmpty());
        return run.output(output).value();
    }
}
