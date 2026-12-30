package dev.signalindustries.core.plc;

import dev.signalindustries.core.plc.Expression.Comparison;
import dev.signalindustries.core.plc.Expression.OfNumber;
import dev.signalindustries.core.plc.Expression.OfSwitch;
import dev.signalindustries.core.plc.Expression.Operator;
import dev.signalindustries.core.plc.ProgramError.Kind;
import dev.signalindustries.core.signal.AnalogSignal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns tokens into statements by recursive descent, and checks names and types on the way. Stops at
 * the first error.
 */
final class Parser {
    private static final Set<String> RESERVED = Set.of("input", "output", "var", "timer", "counter", "for", "reset",
        "if", "then", "elseif", "else", "end", "and", "or", "not", "mod", "on", "off");
    private static final Map<String, Comparison> COMPARISONS = Map.of(
        "<", Comparison.LESS, "<=", Comparison.LESS_OR_EQUAL,
        ">", Comparison.GREATER, ">=", Comparison.GREATER_OR_EQUAL,
        "==", Comparison.EQUAL, "!=", Comparison.NOT_EQUAL);
    private static final Map<String, Operator> SUM_OPERATORS = Map.of("+", Operator.ADD, "-", Operator.SUBTRACT);
    private static final Map<String, Operator> PRODUCT_OPERATORS = Map.of(
        "*", Operator.MULTIPLY, "/", Operator.DIVIDE, "mod", Operator.MODULO);
    private static final Map<String, Integer> TICKS_PER_UNIT = Map.of(
        "tick", 1, "ticks", 1, "s", 20, "min", 20 * 60);
    private static final double MAX_DURATION = 1_000_000_000;
    /** What can follow the gain of a "pid". */
    private static final Set<String> PID_SETTINGS = Set.of("integral", "derivative", "limit", "every", "reset");
    /** Half a second. The sensors measure as often. */
    private static final int DEFAULT_PID_INTERVAL = 10;

    enum SymbolKind {
        INPUT, OUTPUT, NUMBER, SWITCH, TIMER, COUNTER, FILTER, PID;

        boolean isSwitch() {
            return this == SWITCH || this == TIMER;
        }
    }

    /** @param slot in {@link #numbers} or {@link #switches}, depending on the kind */
    record Symbol(SymbolKind kind, int slot) {
    }

    /** @param duration of a timer, or the interval of a PID controller, in scans */
    record Timed(String name, int duration) {
    }

    private final List<Token> tokens;
    private int position;
    /** Nested parentheses, signs, "not" and "if". Each of them is a recursive call here and when the program runs. */
    private int depth;
    private int openIfs;

    final Map<String, Symbol> symbols = new HashMap<>();
    final List<Program.Connection> inputs = new ArrayList<>();
    final List<Program.Connection> outputs = new ArrayList<>();
    /** The first values of the slots. */
    final List<Double> numbers = new ArrayList<>();
    final List<Boolean> switches = new ArrayList<>();
    final List<Timed> timers = new ArrayList<>();
    final List<String> counters = new ArrayList<>();
    final List<Timed> pids = new ArrayList<>();
    /** The inputs that the program checks with "missing". Indexes in {@link #inputs}. */
    final Set<Integer> checkedInputs = new HashSet<>();

    Parser(List<Token> tokens) {
        this.tokens = tokens;
    }

    List<Statement> parse() throws ProgramException {
        List<Statement> statements = block();
        if (peek().kind() != Token.Kind.END_OF_PROGRAM) {
            // An "end" or "else" without an "if".
            throw new ProgramException(Kind.STATEMENT_EXPECTED, peek());
        }
        return statements;
    }

    /** Reads statements up to a word that ends the block, or to the end of the program. */
    private List<Statement> block() throws ProgramException {
        List<Statement> statements = new ArrayList<>();
        while (true) {
            while (peek().kind() == Token.Kind.END_OF_LINE) {
                advance();
            }
            if (endsBlock(peek())) {
                return List.copyOf(statements);
            }
            statement(statements);
            if (peek().kind() != Token.Kind.END_OF_LINE && !endsBlock(peek())) {
                throw new ProgramException(Kind.END_OF_LINE_EXPECTED, peek());
            }
        }
    }

    private static boolean endsBlock(Token token) {
        return token.kind() == Token.Kind.END_OF_PROGRAM || token.is("elseif") || token.is("else") || token.is("end");
    }

    private void statement(List<Statement> statements) throws ProgramException {
        Token first = advance();
        if (first.kind() != Token.Kind.WORD) {
            throw new ProgramException(Kind.STATEMENT_EXPECTED, first);
        }
        switch (first.text()) {
            case "input" -> connection(first, SymbolKind.INPUT, inputs);
            case "output" -> connection(first, SymbolKind.OUTPUT, outputs);
            case "var" -> variable(first);
            case "timer" -> statements.add(timer(first));
            case "counter" -> statements.add(counter(first));
            case "if" -> statements.add(ifStatement(first));
            default -> statements.add(laterStatement(first));
        }
    }

    /**
     * Reads the statements that were added after the first version of the language. Their words are not
     * reserved, because older programs may use them as names. They stand only where older programs could
     * not have a word.
     */
    private Statement laterStatement(Token first) throws ProgramException {
        if (peek().kind() != Token.Kind.SYMBOL) {
            if (first.is("filter")) {
                return filter(first);
            }
            if (first.is("pid")) {
                return pid(first);
            }
        }
        return assignment(first);
    }

    private void connection(Token first, SymbolKind kind, List<Program.Connection> connections) throws ProgramException {
        Token name = newName(first);
        Token color = advance();
        int channel = Channels.NAMES.indexOf(color.text());
        if (channel < 0) {
            throw new ProgramException(Kind.COLOR_EXPECTED, color);
        }
        for (List<Program.Connection> used : List.of(inputs, outputs)) {
            if (used.stream().anyMatch(connection -> connection.channel() == channel)) {
                throw new ProgramException(Kind.COLOR_IN_USE, color, color.text());
            }
        }
        connections.add(new Program.Connection(name.text(), channel, numbers.size()));
        declareNumber(name, kind, 0);
    }

    private void variable(Token first) throws ProgramException {
        Token name = newName(first);
        boolean negative = accept("-");
        Token value = advance();
        if (value.kind() == Token.Kind.NUMBER) {
            declareNumber(name, SymbolKind.NUMBER, negative ? -value.number() : value.number());
        } else if (!negative && (value.is("on") || value.is("off"))) {
            declareSwitch(name, SymbolKind.SWITCH, value.is("on"));
        } else {
            throw new ProgramException(Kind.FIRST_VALUE_EXPECTED, value);
        }
    }

    private Statement timer(Token first) throws ProgramException {
        Token name = newName(first);
        OfSwitch condition = condition();
        expect("for");
        int duration = duration();
        timers.add(new Timed(name.text(), duration));
        return new Statement.Timer(timers.size() - 1, declareSwitch(name, SymbolKind.TIMER, false), condition, duration);
    }

    private Statement counter(Token first) throws ProgramException {
        Token name = newName(first);
        OfSwitch condition = condition();
        expect("reset");
        OfSwitch reset = condition();
        counters.add(name.text());
        return new Statement.Counter(counters.size() - 1, declareNumber(name, SymbolKind.COUNTER, 0), condition, reset);
    }

    private Statement filter(Token first) throws ProgramException {
        Token name = newName(first);
        OfNumber value = number();
        expect("over");
        int duration = duration();
        return new Statement.Filter(declareNumber(name, SymbolKind.FILTER, Double.NaN), value, duration, name);
    }

    private Statement pid(Token first) throws ProgramException {
        Token name = newName(first);
        OfNumber value = number();
        expect("to");
        OfNumber target = number();
        expect("gain");
        OfNumber gain = number();

        int integral = Statement.Pid.OFF;
        int derivative = Statement.Pid.OFF;
        double lower = AnalogSignal.MIN_VALUE;
        double upper = AnalogSignal.MAX_VALUE;
        int interval = DEFAULT_PID_INTERVAL;
        OfSwitch reset = new Expression.SwitchConstant(false);
        Set<String> used = new HashSet<>();
        while (PID_SETTINGS.contains(peek().text())) {
            Token setting = advance();
            if (!used.add(setting.text())) {
                throw new ProgramException(Kind.SETTING_REPEATED, setting, setting.text());
            }
            switch (setting.text()) {
                case "integral" -> integral = duration();
                case "derivative" -> derivative = duration();
                case "every" -> interval = duration();
                case "reset" -> reset = condition();
                default -> {
                    Token start = peek();
                    lower = fixedNumber();
                    expect("to");
                    upper = fixedNumber();
                    if (lower >= upper) {
                        throw new ProgramException(Kind.LIMITS_INVALID, start);
                    }
                }
            }
        }
        pids.add(new Timed(name.text(), interval));
        return new Statement.Pid(pids.size() - 1, declareNumber(name, SymbolKind.PID, 0), value, target, gain,
            integral, derivative, lower, upper, interval, reset, name);
    }

    private OfNumber number() throws ProgramException {
        Token start = peek();
        return asNumber(expression(), start);
    }

    private double fixedNumber() throws ProgramException {
        boolean negative = accept("-");
        Token number = advance();
        if (number.kind() != Token.Kind.NUMBER) {
            throw new ProgramException(Kind.FIXED_NUMBER_EXPECTED, number);
        }
        return negative ? -number.number() : number.number();
    }

    private int duration() throws ProgramException {
        Token number = advance();
        Integer ticksPerUnit = TICKS_PER_UNIT.get(peek().text());
        if (number.kind() != Token.Kind.NUMBER || ticksPerUnit == null) {
            throw new ProgramException(Kind.DURATION_EXPECTED, number);
        }
        advance();
        double ticks = number.number() * ticksPerUnit;
        // Tolerates that a number such as 1.1 is not exact.
        if (ticks < 0.5 || ticks > MAX_DURATION || Math.abs(ticks - Math.rint(ticks)) > 1e-6) {
            throw new ProgramException(Kind.DURATION_INVALID, number);
        }
        return (int) Math.rint(ticks);
    }

    private Statement ifStatement(Token first) throws ProgramException {
        enter(first);
        openIfs++;
        List<Statement.Branch> branches = new ArrayList<>();
        List<Statement> otherwise = List.of();
        do {
            OfSwitch condition = condition();
            expect("then");
            branches.add(new Statement.Branch(condition, block()));
        } while (accept("elseif"));
        if (accept("else")) {
            otherwise = block();
        }
        if (peek().kind() == Token.Kind.END_OF_PROGRAM) {
            throw new ProgramException(Kind.END_MISSING, first);
        }
        expect("end");
        openIfs--;
        depth--;
        return new Statement.If(List.copyOf(branches), otherwise);
    }

    private Statement assignment(Token name) throws ProgramException {
        if (RESERVED.contains(name.text())) {
            throw new ProgramException(Kind.STATEMENT_EXPECTED, name);
        }
        Symbol symbol = lookUp(name);
        if (symbol.kind != SymbolKind.OUTPUT && symbol.kind != SymbolKind.NUMBER && symbol.kind != SymbolKind.SWITCH) {
            throw new ProgramException(Kind.READ_ONLY, name, name.text());
        }
        expect("=");
        Token start = peek();
        Expression value = expression();
        return switch (symbol.kind) {
            case SWITCH -> new Statement.SetSwitch(symbol.slot, asSwitch(value, start));
            case OUTPUT -> new Statement.SetOutput(symbol.slot,
                value instanceof OfSwitch on ? new Expression.SwitchAsSignal(on) : asNumber(value, start));
            default -> new Statement.SetNumber(symbol.slot, asNumber(value, start));
        };
    }

    private OfSwitch condition() throws ProgramException {
        Token start = peek();
        return asSwitch(expression(), start);
    }

    private Expression expression() throws ProgramException {
        Token start = peek();
        Expression first = conjunction();
        if (!peek().is("or")) {
            return first;
        }
        List<OfSwitch> operands = new ArrayList<>(List.of(asSwitch(first, start)));
        while (accept("or")) {
            Token next = peek();
            operands.add(asSwitch(conjunction(), next));
        }
        return new Expression.Or(List.copyOf(operands));
    }

    private Expression conjunction() throws ProgramException {
        Token start = peek();
        Expression first = negation();
        if (!peek().is("and")) {
            return first;
        }
        List<OfSwitch> operands = new ArrayList<>(List.of(asSwitch(first, start)));
        while (accept("and")) {
            Token next = peek();
            operands.add(asSwitch(negation(), next));
        }
        return new Expression.And(List.copyOf(operands));
    }

    private Expression negation() throws ProgramException {
        if (!peek().is("not")) {
            return comparison();
        }
        enter(advance());
        Token start = peek();
        OfSwitch operand = asSwitch(negation(), start);
        depth--;
        return new Expression.Not(operand);
    }

    private Expression comparison() throws ProgramException {
        Token leftStart = peek();
        Expression left = sum();
        Comparison comparison = operator(COMPARISONS);
        if (comparison == null) {
            return left;
        }
        Token symbol = advance();
        Token rightStart = peek();
        Expression right = sum();
        boolean equality = comparison == Comparison.EQUAL || comparison == Comparison.NOT_EQUAL;
        if (equality && (left instanceof OfSwitch || right instanceof OfSwitch)) {
            if (!canBeSwitch(left) || !canBeSwitch(right)) {
                throw new ProgramException(Kind.DIFFERENT_TYPES, symbol);
            }
            return new Expression.SwitchComparison(asSwitch(left, leftStart), asSwitch(right, rightStart),
                comparison == Comparison.EQUAL);
        }
        return new Expression.NumberComparison(comparison, asNumber(left, leftStart), asNumber(right, rightStart));
    }

    private Expression sum() throws ProgramException {
        Token start = peek();
        Expression first = product();
        if (operator(SUM_OPERATORS) == null) {
            return first;
        }
        List<Expression.Term> terms = new ArrayList<>();
        OfNumber firstNumber = asNumber(first, start);
        for (Operator operator = operator(SUM_OPERATORS); operator != null; operator = operator(SUM_OPERATORS)) {
            Token symbol = advance();
            Token next = peek();
            terms.add(new Expression.Term(operator, asNumber(product(), next), symbol));
        }
        return new Expression.Calculation(firstNumber, List.copyOf(terms));
    }

    private Expression product() throws ProgramException {
        Token start = peek();
        Expression first = sign();
        if (operator(PRODUCT_OPERATORS) == null) {
            return first;
        }
        List<Expression.Term> terms = new ArrayList<>();
        OfNumber firstNumber = asNumber(first, start);
        for (Operator operator = operator(PRODUCT_OPERATORS); operator != null; operator = operator(PRODUCT_OPERATORS)) {
            Token symbol = advance();
            Token next = peek();
            terms.add(new Expression.Term(operator, asNumber(sign(), next), symbol));
        }
        return new Expression.Calculation(firstNumber, List.copyOf(terms));
    }

    private Expression sign() throws ProgramException {
        if (!peek().is("-")) {
            return value();
        }
        enter(advance());
        Token start = peek();
        OfNumber operand = asNumber(sign(), start);
        depth--;
        return new Expression.Negative(operand);
    }

    private Expression value() throws ProgramException {
        Token token = advance();
        if (token.kind() == Token.Kind.NUMBER) {
            return new Expression.NumberConstant(token.number());
        }
        if (token.is("on") || token.is("off")) {
            return new Expression.SwitchConstant(token.is("on"));
        }
        if (token.is("(")) {
            enter(token);
            Expression inside = expression();
            expect(")");
            depth--;
            return inside;
        }
        if (token.kind() != Token.Kind.WORD || RESERVED.contains(token.text())) {
            throw new ProgramException(Kind.VALUE_EXPECTED, token);
        }
        // Not a reserved word either, see laterStatement.
        if (token.is("missing") && !symbols.containsKey(token.text())) {
            return missing();
        }
        Symbol symbol = lookUp(token);
        return switch (symbol.kind) {
            case INPUT, OUTPUT -> new Expression.Signal(symbol.slot);
            case NUMBER, COUNTER, FILTER, PID -> new Expression.NumberVariable(symbol.slot);
            case SWITCH, TIMER -> new Expression.SwitchVariable(symbol.slot);
        };
    }

    /** Reads the input after the word "missing". */
    private OfSwitch missing() throws ProgramException {
        Token name = advance();
        for (int i = 0; i < inputs.size(); i++) {
            if (name.kind() == Token.Kind.WORD && inputs.get(i).name().equals(name.text())) {
                checkedInputs.add(i);
                return new Expression.Missing(i);
            }
        }
        throw new ProgramException(Kind.INPUT_EXPECTED, name);
    }

    private static boolean canBeSwitch(Expression expression) {
        return expression instanceof OfSwitch || expression instanceof Expression.Signal;
    }

    private static OfSwitch asSwitch(Expression expression, Token start) throws ProgramException {
        return switch (expression) {
            case OfSwitch on -> on;
            case Expression.Signal signal -> new Expression.IsOn(signal);
            case OfNumber number -> throw new ProgramException(Kind.SWITCH_EXPECTED, start);
        };
    }

    private static OfNumber asNumber(Expression expression, Token start) throws ProgramException {
        if (expression instanceof OfNumber number) {
            return number;
        }
        throw new ProgramException(Kind.NUMBER_EXPECTED, start);
    }

    /** Reads the new name after the first word of a declaration, and the "=" that follows it. */
    private Token newName(Token first) throws ProgramException {
        if (openIfs > 0) {
            throw new ProgramException(Kind.ONLY_OUTSIDE_IF, first, first.text());
        }
        Token name = advance();
        if (name.kind() != Token.Kind.WORD) {
            throw new ProgramException(Kind.NAME_EXPECTED, name);
        }
        if (RESERVED.contains(name.text())) {
            throw new ProgramException(Kind.RESERVED_WORD, name, name.text());
        }
        if (symbols.containsKey(name.text())) {
            throw new ProgramException(Kind.NAME_IN_USE, name, name.text());
        }
        if (symbols.size() == Program.MAX_NAMES) {
            throw new ProgramException(Kind.TOO_MANY_NAMES, name, String.valueOf(Program.MAX_NAMES));
        }
        expect("=");
        return name;
    }

    private int declareNumber(Token name, SymbolKind kind, double firstValue) {
        symbols.put(name.text(), new Symbol(kind, numbers.size()));
        numbers.add(firstValue);
        return numbers.size() - 1;
    }

    private int declareSwitch(Token name, SymbolKind kind, boolean firstValue) {
        symbols.put(name.text(), new Symbol(kind, switches.size()));
        switches.add(firstValue);
        return switches.size() - 1;
    }

    private Symbol lookUp(Token name) throws ProgramException {
        Symbol symbol = symbols.get(name.text());
        if (symbol == null) {
            throw new ProgramException(Kind.UNKNOWN_NAME, name, name.text());
        }
        return symbol;
    }

    /** The caller decreases {@link #depth} again. After an error it no longer matters. */
    private void enter(Token token) throws ProgramException {
        depth++;
        if (depth > Program.MAX_DEPTH) {
            throw new ProgramException(Kind.TOO_DEEP, token, String.valueOf(Program.MAX_DEPTH));
        }
    }

    /** What the next token stands for, or null if it is not one of these operators. */
    private <T> T operator(Map<String, T> operators) {
        return operators.get(peek().text());
    }

    private Token peek() {
        return tokens.get(position);
    }

    /** The last token marks the end of the program and is never passed. */
    private Token advance() {
        Token token = tokens.get(position);
        if (position < tokens.size() - 1) {
            position++;
        }
        return token;
    }

    private boolean accept(String expected) {
        if (peek().is(expected)) {
            advance();
            return true;
        }
        return false;
    }

    private void expect(String expected) throws ProgramException {
        if (!accept(expected)) {
            throw new ProgramException(Kind.EXPECTED, peek(), expected);
        }
    }
}
