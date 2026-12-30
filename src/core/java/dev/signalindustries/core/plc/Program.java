package dev.signalindustries.core.plc;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A checked program for a controller. Immutable; {@link #start} gives each controller its own
 * variables.
 *
 * <p>The language has no loops, jumps or functions. Every statement runs at most once per scan, so the
 * length of a program limits how long a scan takes. The language is described in docs/plc-language.md
 * and the reasons for it in docs/adr/0008-plc-language.md.
 */
public final class Program {
    /** In characters. Stays below the 32767 bytes that Minecraft allows for a packet from a client. */
    public static final int MAX_LENGTH = 8192;
    public static final int MAX_NAMES = 64;
    public static final int MAX_DEPTH = 32;

    /** With numbers of very different size, the processor needs many steps for a remainder. Measured. */
    private static final int SIZE_OF_MOD = 50;

    /**
     * An input or output.
     *
     * @param channel index in {@link Channels#NAMES}
     * @param slot in {@link ProgramRun#numbers}
     */
    public record Connection(String name, int channel, int slot) {
    }

    private final List<Connection> inputs;
    private final List<Connection> outputs;
    private final int size;

    final List<Statement> statements;
    final double[] numbers;
    final boolean[] switches;
    /** What each name stands for. */
    final Map<String, Parser.Symbol> symbols;
    final List<Parser.Timed> timers;
    /** The names. */
    final List<String> counters;
    final List<Parser.Timed> pids;
    /** The inputs without which the program can run. Indexes in {@link #inputs}. */
    private final Set<Integer> checkedInputs;

    private Program(List<Statement> statements, Parser parser, int size) {
        this.statements = statements;
        this.inputs = List.copyOf(parser.inputs);
        this.outputs = List.copyOf(parser.outputs);
        this.numbers = parser.numbers.stream().mapToDouble(Double::doubleValue).toArray();
        this.switches = new boolean[parser.switches.size()];
        for (int i = 0; i < switches.length; i++) {
            switches[i] = parser.switches.get(i);
        }
        this.symbols = Map.copyOf(parser.symbols);
        this.timers = List.copyOf(parser.timers);
        this.counters = List.copyOf(parser.counters);
        this.pids = List.copyOf(parser.pids);
        this.checkedInputs = Set.copyOf(parser.checkedInputs);
        this.size = size;
    }

    /** @throws ProgramException with the first error in the text */
    public static Program compile(String source) throws ProgramException {
        if (source.length() > MAX_LENGTH) {
            throw new ProgramException(ProgramError.Kind.TOO_LONG, 1, 1, String.valueOf(MAX_LENGTH));
        }
        List<Token> tokens = Lexer.split(source);
        Parser parser = new Parser(tokens);
        List<Statement> statements = parser.parse();
        int size = tokens.stream().mapToInt(Program::size).sum();
        return new Program(statements, parser, size);
    }

    private static int size(Token token) {
        return switch (token.kind()) {
            case END_OF_LINE, END_OF_PROGRAM -> 0;
            default -> token.is("mod") ? SIZE_OF_MOD : 1;
        };
    }

    public List<Connection> inputs() {
        return inputs;
    }

    public List<Connection> outputs() {
        return outputs;
    }

    /**
     * The number of words, numbers and symbols, with a higher count for slow ones. No scan takes longer
     * than proportional to this.
     */
    public int size() {
        return size;
    }

    /** Whether the program pauses without a signal on this input, because it never checks if it is missing. */
    public boolean needs(int input) {
        return !checkedInputs.contains(input);
    }

    /** Runs the program from the beginning. */
    public ProgramRun start() {
        return new ProgramRun(this);
    }

    /**
     * Continues the program after its chunk was loaded. Ignores everything in the state that this program
     * cannot have, so it accepts damaged data.
     */
    public ProgramRun resume(ProgramState state) {
        ProgramRun run = new ProgramRun(this);
        run.restore(state);
        return run;
    }
}
