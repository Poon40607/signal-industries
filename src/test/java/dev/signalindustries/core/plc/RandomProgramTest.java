package dev.signalindustries.core.plc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Properties that must hold for every program, checked with random ones. The seeds are fixed. */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class RandomProgramTest {
    private static final List<String> PIECES = List.of("input", "output", "var", "timer", "counter", "for", "reset", "if",
        "then", "elseif", "else", "end", "and", "or", "not", "mod", "on", "off", "=", "==", "!=", "<", "<=", ">", ">=",
        "missing", "filter", "over", "pid", "to", "gain", "integral", "derivative", "limit", "every",
        "+", "-", "*", "/", "(", ")", "\n", "\n", "a", "b", "white", "red", "5", "0", "1.5", "s", "ticks", "# x", "$", "\u0E01\u0E34");

    /** Whatever a player or a modified client sends, the only possible result is a program or an error. */
    @Test
    void anyTextGivesAProgramOrAnError() {
        Random random = new Random(1);
        int programs = 0;
        for (int i = 0; i < 100_000; i++) {
            StringBuilder text = new StringBuilder(random.nextBoolean() ? "input a = blue\nvar b = 0\n" : "");
            for (int length = random.nextInt(12); length > 0; length--) {
                if (random.nextInt(20) == 0) {
                    text.append((char) random.nextInt(0x10000));
                } else {
                    text.append(PIECES.get(random.nextInt(PIECES.size()))).append(' ');
                }
            }
            programs += runs(text.toString()) ? 1 : 0;
        }
        assertTrue(programs > 1000, "too few texts were programs: " + programs);
    }

    /** Programs that are almost right reach deeper than pure noise. */
    @Test
    void aDamagedProgramGivesAProgramOrAnError() {
        Random random = new Random(2);
        int programs = 0;
        for (int i = 0; i < 10_000; i++) {
            StringBuilder text = new StringBuilder(new Generator(random).program());
            int start = random.nextInt(text.length());
            if (random.nextBoolean()) {
                text.delete(start, Math.min(text.length(), start + 1 + random.nextInt(4)));
            } else {
                text.insert(start, PIECES.get(random.nextInt(PIECES.size())));
            }
            programs += runs(text.toString()) ? 1 : 0;
        }
        assertTrue(programs > 500 && programs < 9500, "programs: " + programs);
    }

    private static boolean runs(String text) {
        ProgramRun run;
        try {
            run = Program.compile(text).start();
        } catch (ProgramException e) {
            int lines = (int) text.chars().filter(c -> c == '\n').count() + 1;
            assertTrue(e.error().line() >= 1 && e.error().line() <= lines && e.error().column() >= 1, e.getMessage());
            return false;
        }
        for (int step = 0; step < 5; step++) {
            int value = step * 16_000;
            run.scan(i -> value == 0 ? null : new AnalogSignal(value));
        }
        return true;
    }

    /**
     * A controller sleeps when the program is settled and its inputs stay the same. The outputs must be
     * the same as those of a controller that never sleeps.
     */
    @Test
    void sleepingDoesNotChangeTheOutputs() throws ProgramException {
        Random random = new Random(3);
        int slept = 0;
        int changed = 0;
        int faults = 0;
        for (int i = 0; i < 3_000; i++) {
            String text = new Generator(random).program();
            Program program = Program.compile(text);
            ProgramRun sleeper = program.start();
            ProgramRun awake = program.start();
            int[] inputs = {0, 0};
            boolean woken = true;
            for (int step = 0; step < 60; step++) {
                if (random.nextInt(8) == 0) {
                    inputs[random.nextInt(2)] = random.nextInt(4) * 20_000;
                    woken = true;
                }
                List<AnalogSignal> before = outputs(awake);
                awake.scan(input -> new AnalogSignal(inputs[input]));
                if (woken) {
                    sleeper.scan(input -> new AnalogSignal(inputs[input]));
                    woken = !sleeper.isSettled();
                } else {
                    slept++;
                }
                assertEquals(outputs(awake), outputs(sleeper), "step " + step + " of\n" + text);
                assertEquals(awake.fault(), sleeper.fault());
                changed += outputs(awake).equals(before) ? 0 : 1;
            }
            faults += awake.fault().isPresent() ? 1 : 0;
        }
        assertTrue(slept > 10_000, "hardly any controller slept: " + slept);
        assertTrue(changed > 10_000, "hardly any output changed: " + changed);
        assertTrue(faults > 100 && faults < 1_000, "programs that stopped: " + faults);
    }

    /** A controller whose chunk is unloaded in between has to continue as if nothing had happened. */
    @Test
    void savingAndLoadingDoesNotChangeTheOutputs() throws ProgramException {
        Random random = new Random(4);
        int loaded = 0;
        int changed = 0;
        int faults = 0;
        int paused = 0;
        for (int i = 0; i < 3_000; i++) {
            String text = new Generator(random).program();
            Program program = Program.compile(text);
            ProgramRun original = program.start();
            ProgramRun copy = program.start();
            int[] inputs = {0, 0};
            // Saving is exact while no input is in the short time between its last signal and its loss.
            int stepsWithSameInputs = 0;
            for (int step = 0; step < 120; step++) {
                stepsWithSameInputs++;
                if (random.nextInt(30) == 0) {
                    inputs[random.nextInt(2)] = random.nextInt(5) * 20_000 - 20_000;
                    stepsWithSameInputs = 0;
                }
                if (stepsWithSameInputs > 21 && random.nextInt(5) == 0) {
                    // Compiled again, as in the game.
                    copy = Program.compile(text).resume(copy.state());
                    loaded++;
                }
                List<AnalogSignal> before = outputs(original);
                for (ProgramRun run : List.of(original, copy)) {
                    run.scan(input -> inputs[input] < 0 ? null : new AnalogSignal(inputs[input]));
                }
                assertEquals(outputs(original), outputs(copy), "step " + step + " of\n" + text);
                assertEquals(original.fault(), copy.fault());
                assertEquals(original.isPaused(), copy.isPaused());
                changed += outputs(original).equals(before) ? 0 : 1;
            }
            faults += original.fault().isPresent() ? 1 : 0;
            paused += original.isPaused() ? 1 : 0;
        }
        assertTrue(loaded > 10_000, "hardly any program was loaded: " + loaded);
        assertTrue(changed > 10_000, "hardly any output changed: " + changed);
        assertTrue(faults > 100 && faults < 1_500, "programs that stopped: " + faults);
        assertTrue(paused > 100 && paused < 2_500, "programs that paused: " + paused);
    }

    private static List<AnalogSignal> outputs(ProgramRun run) {
        return List.of(run.output(0), run.output(1));
    }

    /** Writes valid programs with two inputs, two outputs, and all kinds of statements. */
    private static final class Generator {
        private static final List<String> COMPARISONS = List.of("<", "<=", ">", ">=", "==", "!=");
        private static final List<String> OPERATORS = List.of("+", "-", "+", "-", "*", "/");

        private final Random random;
        private final List<String> numbers = new ArrayList<>(List.of("a", "b", "p", "q", "n"));
        private final List<String> switches = new ArrayList<>(List.of("a", "p", "s"));
        private final StringBuilder text = new StringBuilder("""
            input a = white
            input b = red
            output p = blue
            output q = green
            var n = 1
            var s = off
            """);

        Generator(Random random) {
            this.random = random;
        }

        String program() {
            for (int i = random.nextInt(3); i > 0; i--) {
                String name = "t" + i;
                text.append("timer ").append(name).append(" = ").append(condition(2)).append(" for ")
                    .append(1 + random.nextInt(9)).append(" ticks\n");
                switches.add(name);
            }
            for (int i = random.nextInt(3); i > 0; i--) {
                String name = "c" + i;
                text.append("counter ").append(name).append(" = ").append(condition(2)).append(" reset ")
                    .append(condition(1)).append('\n');
                numbers.add(name);
            }
            for (int i = random.nextInt(3); i > 0; i--) {
                String name = "f" + i;
                text.append("filter ").append(name).append(" = ").append(number(1)).append(" over ")
                    .append(1 + random.nextInt(4)).append(" ticks\n");
                numbers.add(name);
            }
            for (int i = random.nextInt(3); i > 0; i--) {
                String name = "x" + i;
                text.append("pid ").append(name).append(" = ").append(number(1)).append(" to ").append(number(1))
                    .append(" gain ").append(number(0)).append(" / 9000").append(settings()).append('\n');
                numbers.add(name);
            }
            block(2);
            // Makes sure that everything the program does can be seen.
            text.append("p = p + n mod 1000\nif s then q = ").append(number(1)).append(" else q = 5 end\n");
            return text.toString();
        }

        private void block(int depth) {
            for (int i = 1 + random.nextInt(3); i > 0; i--) {
                switch (random.nextInt(depth > 0 ? 5 : 4)) {
                    case 0 -> text.append("n = ").append(number(2)).append('\n');
                    case 1 -> text.append("s = ").append(condition(2)).append('\n');
                    case 2 -> text.append("p = ").append(number(2)).append('\n');
                    case 3 -> text.append("q = ").append(random.nextBoolean() ? number(1) : condition(2)).append('\n');
                    default -> {
                        text.append("if ").append(condition(2)).append(" then\n");
                        block(depth - 1);
                        if (random.nextBoolean()) {
                            text.append("elseif ").append(condition(1)).append(" then\n");
                            block(depth - 1);
                        }
                        if (random.nextBoolean()) {
                            text.append("else\n");
                            block(depth - 1);
                        }
                        text.append("end\n");
                    }
                }
            }
        }

        /** Any selection of the settings of a "pid", in any order. */
        private String settings() {
            List<String> settings = new ArrayList<>(List.of("integral " + (1 + random.nextInt(40)) + " ticks",
                "derivative " + (1 + random.nextInt(9)) + " ticks", "limit " + -random.nextInt(9000) + " to 30000",
                "every " + (1 + random.nextInt(5)) + " ticks", "reset " + condition(1)));
            Collections.shuffle(settings, random);
            return String.join("", settings.subList(0, random.nextInt(6)).stream().map(setting -> " " + setting).toList());
        }

        private String number(int depth) {
            if (depth == 0 || random.nextInt(3) == 0) {
                return random.nextInt(3) == 0 ? String.valueOf(random.nextInt(5) * 7000) : pick(numbers);
            }
            return switch (random.nextInt(4)) {
                case 0 -> "-" + "(" + number(depth - 1) + ")";
                case 1 -> "(" + number(depth - 1) + ") " + pick(OPERATORS) + " " + number(depth - 1);
                case 2 -> "(" + number(depth - 1) + ") mod " + (3 + random.nextInt(50_000));
                default -> number(depth - 1) + " " + pick(OPERATORS) + " " + number(depth - 1);
            };
        }

        private String condition(int depth) {
            if (depth == 0 || random.nextInt(3) == 0) {
                return switch (random.nextInt(24)) {
                    case 0, 1, 2 -> random.nextBoolean() ? "on" : "off";
                    case 3 -> random.nextBoolean() ? "missing a" : "missing b";
                    default -> pick(switches);
                };
            }
            return switch (random.nextInt(4)) {
                case 0 -> "not (" + condition(depth - 1) + ")";
                case 1 -> "(" + condition(depth - 1) + (random.nextBoolean() ? " and " : " or ") + condition(depth - 1) + ")";
                default -> number(depth - 1) + " " + pick(COMPARISONS) + " " + number(depth - 1);
            };
        }

        private String pick(List<String> choices) {
            return choices.get(random.nextInt(choices.size()));
        }
    }
}
