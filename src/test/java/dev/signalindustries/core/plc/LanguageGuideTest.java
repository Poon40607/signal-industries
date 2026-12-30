package dev.signalindustries.core.plc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.signalindustries.core.signal.AnalogSignal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The examples in docs/plc-language.md must work, because players copy them. */
class LanguageGuideTest {
    private static final Pattern EXAMPLE = Pattern.compile("```plc\\R(.*?)```", Pattern.DOTALL);

    private final List<ProgramRun> examples;

    LanguageGuideTest() throws IOException, ProgramException {
        String guide = Files.readString(Path.of("docs/plc-language.md"));
        List<String> sources = EXAMPLE.matcher(guide).results().map((MatchResult match) -> match.group(1)).toList();
        assertEquals(4, sources.size());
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
    void blinksOncePerSecond() {
        ProgramRun run = examples.get(1);
        for (int tick = 1; tick <= 60; tick++) {
            assertEquals(tick % 20 < 10 ? 65_535 : 0, output(run, 0), "tick " + tick);
        }
    }

    @Test
    void aButtonSwitchesOnAndOff() {
        ProgramRun run = examples.get(2);
        assertEquals(65_535, output(run, 0, 65_535));
        assertEquals(65_535, output(run, 0, 65_535));
        assertEquals(65_535, output(run, 0, 0));
        assertEquals(0, output(run, 0, 65_535));
        assertEquals(0, output(run, 0, 0));
    }

    @Test
    void raisesAnAlarmWhenThePumpRunsForTooLong() {
        ProgramRun run = examples.get(3);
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

    private static int output(ProgramRun run, int output, int... inputs) {
        run.scan(i -> new AnalogSignal(inputs[i]));
        assertTrue(run.fault().isEmpty());
        return run.output(output).value();
    }
}
