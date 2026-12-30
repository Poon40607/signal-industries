package dev.signalindustries.core.plc;

import dev.signalindustries.core.plc.Token.Kind;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Divides the text of a program into tokens. Leaves out spaces and comments. */
final class Lexer {
    private static final List<String> LONG_SYMBOLS = List.of("==", "!=", "<=", ">=");
    private static final String SHORT_SYMBOLS = "=<>+-*/()";

    private final String source;
    private final List<Token> tokens = new ArrayList<>();
    private int position;
    private int line = 1;
    private int lineStart;

    private Lexer(String source) {
        this.source = source;
    }

    /** The result always ends with {@link Kind#END_OF_PROGRAM}. */
    static List<Token> split(String source) throws ProgramException {
        Lexer lexer = new Lexer(source);
        while (lexer.position < source.length()) {
            lexer.next();
        }
        lexer.add(Kind.END_OF_PROGRAM, source.length(), 0);
        return lexer.tokens;
    }

    private void next() throws ProgramException {
        char c = source.charAt(position);
        if (c == '\n') {
            add(Kind.END_OF_LINE, position + 1, 0);
            line++;
            lineStart = position;
        } else if (c == ' ' || c == '\t' || c == '\r') {
            position++;
        } else if (c == '#') {
            int end = source.indexOf('\n', position);
            position = end < 0 ? source.length() : end;
        } else if (isDigit(c)) {
            number();
        } else if (Character.isLetter(c) || c == '_') {
            add(Kind.WORD, endOfWord(), 0);
        } else {
            symbol();
        }
    }

    private void number() throws ProgramException {
        int end = endOfDigits(position);
        if (end + 1 < source.length() && source.charAt(end) == '.' && isDigit(source.charAt(end + 1))) {
            end = endOfDigits(end + 1);
        }
        double value = Double.parseDouble(source.substring(position, end));
        if (Double.isInfinite(value)) {
            throw new ProgramException(ProgramError.Kind.NUMBER_TOO_LARGE, line, column());
        }
        add(Kind.NUMBER, end, value);
    }

    private int endOfDigits(int start) {
        int end = start;
        while (end < source.length() && isDigit(source.charAt(end))) {
            end++;
        }
        return end;
    }

    private int endOfWord() {
        int end = position;
        while (end < source.length() && isPartOfWord(source.charAt(end))) {
            end++;
        }
        return end;
    }

    private void symbol() throws ProgramException {
        for (String symbol : LONG_SYMBOLS) {
            if (source.startsWith(symbol, position)) {
                add(Kind.SYMBOL, position + symbol.length(), 0);
                return;
            }
        }
        if (SHORT_SYMBOLS.indexOf(source.charAt(position)) < 0) {
            throw new ProgramException(ProgramError.Kind.UNEXPECTED_CHARACTER, line, column(),
                Character.toString(source.codePointAt(position)));
        }
        add(Kind.SYMBOL, position + 1, 0);
    }

    private void add(Kind kind, int end, double number) {
        tokens.add(new Token(kind, source.substring(position, end).toLowerCase(Locale.ROOT), number, line, column()));
        position = end;
    }

    private int column() {
        return position - lineStart + 1;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    /** Includes the vowel and tone marks of scripts such as Thai, which are not letters of their own. */
    private static boolean isPartOfWord(char c) {
        int type = Character.getType(c);
        return Character.isLetterOrDigit(c) || c == '_' || type == Character.NON_SPACING_MARK
            || type == Character.COMBINING_SPACING_MARK;
    }
}
