package dev.signalindustries.core.plc;

/**
 * One word, number or symbol of a program.
 *
 * @param text in lower case, because programs are not case-sensitive
 * @param number the value of a number, otherwise 0
 */
record Token(Kind kind, String text, double number, int line, int column) {
    enum Kind { WORD, NUMBER, SYMBOL, END_OF_LINE, END_OF_PROGRAM }

    /** Whether this is the given reserved word or symbol. */
    boolean is(String expected) {
        return (kind == Kind.WORD || kind == Kind.SYMBOL) && text.equals(expected);
    }
}
