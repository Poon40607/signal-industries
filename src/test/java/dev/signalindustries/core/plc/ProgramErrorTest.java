package dev.signalindustries.core.plc;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.signalindustries.core.plc.ProgramError.Kind;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Every mistake is reported with the right kind, position and details. */
class ProgramErrorTest {
    /** The first four lines, so that all types of names exist. The mistake is in line 5 or later. */
    private static final String NAMES = """
        input in = white
        output out = red
        var number = 0
        var switch = off
        """;

    private record Mistake(String line, int column, Kind kind, String... details) {
        @Override
        public String toString() {
            return kind + ": " + line.replace("\n", " | ");
        }
    }

    static List<Mistake> mistakes() {
        return List.of(
            new Mistake("number = 1 $ 2", 12, Kind.UNEXPECTED_CHARACTER, "$"),
            new Mistake("number = 1 ! 2", 12, Kind.UNEXPECTED_CHARACTER, "!"),
            new Mistake("number = \uD83D\uDE00", 10, Kind.UNEXPECTED_CHARACTER, "\uD83D\uDE00"),
            new Mistake("number = .5", 10, Kind.UNEXPECTED_CHARACTER, "."),
            new Mistake("number = " + "9".repeat(400), 10, Kind.NUMBER_TOO_LARGE),

            new Mistake("number 5", 8, Kind.EXPECTED, "="),
            new Mistake("number == 5", 8, Kind.EXPECTED, "="),
            new Mistake("number = (1 + 2", 16, Kind.EXPECTED, ")"),
            new Mistake("if switch number = 1 end", 11, Kind.EXPECTED, "then"),
            new Mistake("if switch then else else end", 21, Kind.EXPECTED, "end"),
            new Mistake("timer x = switch", 17, Kind.EXPECTED, "for"),
            new Mistake("counter x = switch", 19, Kind.EXPECTED, "reset"),
            new Mistake("filter x = in for 1 s", 15, Kind.EXPECTED, "over"),
            new Mistake("pid x = in", 11, Kind.EXPECTED, "to"),
            new Mistake("pid x = in to 5 integral 1 s", 17, Kind.EXPECTED, "gain"),
            new Mistake("pid x = in to 5 gain 1 limit 0", 31, Kind.EXPECTED, "to"),

            new Mistake("5 = number", 1, Kind.STATEMENT_EXPECTED),
            new Mistake("then", 1, Kind.STATEMENT_EXPECTED),
            new Mistake("end", 1, Kind.STATEMENT_EXPECTED),
            new Mistake("number = 1 number = 2", 12, Kind.END_OF_LINE_EXPECTED),
            new Mistake("switch = 1 < 2 < 3", 16, Kind.END_OF_LINE_EXPECTED),
            new Mistake("if switch then", 1, Kind.END_MISSING),
            new Mistake("var 5 = 5", 5, Kind.NAME_EXPECTED),
            new Mistake("var", 4, Kind.NAME_EXPECTED),
            new Mistake("number =", 9, Kind.VALUE_EXPECTED),
            new Mistake("number = 1 + * 2", 14, Kind.VALUE_EXPECTED),
            new Mistake("switch = switch == not switch", 20, Kind.VALUE_EXPECTED),
            new Mistake("input x = grey", 11, Kind.COLOR_EXPECTED),
            new Mistake("var x = number", 9, Kind.FIRST_VALUE_EXPECTED),
            new Mistake("var x = -on", 10, Kind.FIRST_VALUE_EXPECTED),
            new Mistake("switch = missing out", 18, Kind.INPUT_EXPECTED),
            new Mistake("switch = missing number", 18, Kind.INPUT_EXPECTED),
            new Mistake("switch = missing later\ninput later = blue", 18, Kind.INPUT_EXPECTED),
            new Mistake("switch = missing (in)", 18, Kind.INPUT_EXPECTED),
            new Mistake("switch = missing", 17, Kind.INPUT_EXPECTED),
            new Mistake("number = missing in", 10, Kind.NUMBER_EXPECTED),
            new Mistake("missing in = off", 1, Kind.UNKNOWN_NAME, "missing"),
            new Mistake("timer x = switch for number", 22, Kind.DURATION_EXPECTED),
            new Mistake("timer x = switch for 5 seconds", 22, Kind.DURATION_EXPECTED),
            new Mistake("timer x = switch for 0 s", 22, Kind.DURATION_INVALID),
            new Mistake("timer x = switch for 0.07 s", 22, Kind.DURATION_INVALID),
            new Mistake("timer x = switch for 1000000001 ticks", 22, Kind.DURATION_INVALID),

            new Mistake("pid 5 = in to 5 gain 1", 5, Kind.NAME_EXPECTED),
            new Mistake("filter", 7, Kind.NAME_EXPECTED),
            new Mistake("pid x = in to 5 gain 1 integral 5", 33, Kind.DURATION_EXPECTED),
            new Mistake("pid x = in to 5 gain 1 every 0 s", 30, Kind.DURATION_INVALID),
            new Mistake("pid x = in to 5 gain 1 limit 0 to number", 35, Kind.FIXED_NUMBER_EXPECTED),
            new Mistake("pid x = in to 5 gain 1 limit -on to 5", 31, Kind.FIXED_NUMBER_EXPECTED),
            new Mistake("pid x = in to 5 gain 1 limit 7 to 7", 30, Kind.LIMITS_INVALID),
            new Mistake("pid x = in to 5 gain 1 limit 5 to -7", 30, Kind.LIMITS_INVALID),
            new Mistake("pid x = in to 5 gain 1 every 1 s every 2 s", 34, Kind.SETTING_REPEATED, "every"),
            new Mistake("pid x = in to 5 gain 1 gain 2", 24, Kind.END_OF_LINE_EXPECTED),

            new Mistake("var end = 5", 5, Kind.RESERVED_WORD, "end"),
            new Mistake("var number = 5", 5, Kind.NAME_IN_USE, "number"),
            new Mistake("var NUMBER = 5", 5, Kind.NAME_IN_USE, "number"),
            new Mistake("input x = red", 11, Kind.COLOR_IN_USE, "red"),
            new Mistake("output x = white", 12, Kind.COLOR_IN_USE, "white"),
            new Mistake("speed = 5", 1, Kind.UNKNOWN_NAME, "speed"),
            new Mistake("number = later\nvar later = 1", 10, Kind.UNKNOWN_NAME, "later"),
            new Mistake("timer x = x for 1 s", 11, Kind.UNKNOWN_NAME, "x"),
            new Mistake("pid x = in to x gain 1", 15, Kind.UNKNOWN_NAME, "x"),
            new Mistake("pid = 5", 1, Kind.UNKNOWN_NAME, "pid"),
            new Mistake("in = 5", 1, Kind.READ_ONLY, "in"),
            new Mistake("timer x = switch for 1 s x = on", 26, Kind.END_OF_LINE_EXPECTED),

            new Mistake("number = switch", 10, Kind.NUMBER_EXPECTED),
            new Mistake("number = 1 + (switch)", 14, Kind.NUMBER_EXPECTED),
            new Mistake("number = -on", 11, Kind.NUMBER_EXPECTED),
            new Mistake("switch = on < off", 10, Kind.NUMBER_EXPECTED),
            new Mistake("filter x = switch over 1 s", 12, Kind.NUMBER_EXPECTED),
            new Mistake("pid x = in to 5 > 3 gain 1", 15, Kind.NUMBER_EXPECTED),
            new Mistake("pid x = in to 5 gain on", 22, Kind.NUMBER_EXPECTED),
            new Mistake("pid x = in to 5 gain 1 reset 5", 30, Kind.SWITCH_EXPECTED),
            new Mistake("switch = 5", 10, Kind.SWITCH_EXPECTED),
            new Mistake("switch = switch and number", 21, Kind.SWITCH_EXPECTED),
            new Mistake("switch = not number", 14, Kind.SWITCH_EXPECTED),
            new Mistake("if in + 1 then end", 4, Kind.SWITCH_EXPECTED),
            new Mistake("switch = number == on", 17, Kind.DIFFERENT_TYPES),
            new Mistake("switch = off != in + 1", 14, Kind.DIFFERENT_TYPES),

            new Mistake("if on then var x = 5 end", 12, Kind.ONLY_OUTSIDE_IF, "var"),
            new Mistake("if on then timer x = on for 1 s end", 12, Kind.ONLY_OUTSIDE_IF, "timer"),
            new Mistake("if on then pid x = in to 5 gain 1 end", 12, Kind.ONLY_OUTSIDE_IF, "pid"),
            new Mistake("if on then filter x = in over 1 s end", 12, Kind.ONLY_OUTSIDE_IF, "filter"),
            new Mistake("number = " + "(".repeat(33), 42, Kind.TOO_DEEP, "32"),
            new Mistake("number = " + "-".repeat(33), 42, Kind.TOO_DEEP, "32"),
            new Mistake("switch = " + "not ".repeat(33), 138, Kind.TOO_DEEP, "32"),
            new Mistake("if on then ".repeat(33), 353, Kind.TOO_DEEP, "32"));
    }

    @ParameterizedTest
    @MethodSource("mistakes")
    void reportsKindAndPosition(Mistake mistake) {
        assertEquals(new ProgramError(mistake.kind, 5, mistake.column, List.of(mistake.details)),
            errorIn(NAMES + mistake.line));
    }

    @Test
    void reportsWhatOnlyTheProgramItselfChangesAsReadOnly() {
        assertEquals(new ProgramError(Kind.READ_ONLY, 2, 1, List.of("x")), errorIn("timer x = on for 1 s\nx = off"));
        assertEquals(new ProgramError(Kind.READ_ONLY, 2, 1, List.of("x")), errorIn("counter x = on reset off\nx = 0"));
        assertEquals(new ProgramError(Kind.READ_ONLY, 2, 1, List.of("x")), errorIn("filter x = 1 over 1 s\nx = 0"));
        assertEquals(new ProgramError(Kind.READ_ONLY, 2, 1, List.of("x")), errorIn("pid x = 1 to 2 gain 1\nx = 0"));
    }

    @Test
    void limitsTheLength() {
        assertDoesNotThrow(() -> Program.compile("#".repeat(Program.MAX_LENGTH)));
        assertEquals(new ProgramError(Kind.TOO_LONG, 1, 1, List.of("8192")), errorIn("#".repeat(Program.MAX_LENGTH + 1)));
    }

    @Test
    void limitsTheNames() {
        String names = IntStream.range(0, Program.MAX_NAMES).mapToObj(i -> "var x" + i + " = 0\n")
            .collect(Collectors.joining());
        assertDoesNotThrow(() -> Program.compile(names));
        assertEquals(new ProgramError(Kind.TOO_MANY_NAMES, 65, 5, List.of("64")), errorIn(names + "var y = 0"));
    }

    @Test
    void allowsTheDeepestNesting() {
        String deepest = "if on then ".repeat(Program.MAX_DEPTH) + "end ".repeat(Program.MAX_DEPTH);
        assertDoesNotThrow(() -> Program.compile(deepest));
        // Blocks and brackets that are closed again do not count.
        assertDoesNotThrow(() -> Program.compile("var x = 0\n" + "if on then x = -(1) end\n".repeat(100)));
    }

    /** So that no kind can be added without a test. */
    @Test
    void coversEveryKind() {
        Set<Kind> tested = mistakes().stream().map(Mistake::kind).collect(Collectors.toCollection(() -> EnumSet.noneOf(Kind.class)));
        tested.addAll(Set.of(Kind.TOO_LONG, Kind.TOO_MANY_NAMES));
        tested.addAll(Set.of(Kind.DIVISION_BY_ZERO, Kind.RESULT_TOO_LARGE)); // ProgramRunTest
        assertEquals(EnumSet.allOf(Kind.class), tested);
    }

    private static ProgramError errorIn(String source) {
        return assertThrows(ProgramException.class, () -> Program.compile(source)).error();
    }
}
