package dev.signalindustries.core.plc;

import java.util.List;

/**
 * What is wrong with a program and where. Contains no text for players, because the game translates
 * each kind.
 *
 * @param line counted from 1
 * @param column counted from 1
 * @param details what the text should mention, such as a name; see {@link Kind}
 */
public record ProgramError(Kind kind, int line, int column, List<String> details) {
    public enum Kind {
        /** Details: the highest number of characters. */
        TOO_LONG,
        /** Details: the character. */
        UNEXPECTED_CHARACTER,
        NUMBER_TOO_LARGE,
        /** Details: the word or symbol that is missing here. */
        EXPECTED,
        STATEMENT_EXPECTED,
        END_OF_LINE_EXPECTED,
        /** An "if" without an "end". The position is that of the "if". */
        END_MISSING,
        NAME_EXPECTED,
        VALUE_EXPECTED,
        COLOR_EXPECTED,
        FIRST_VALUE_EXPECTED,
        /** After "missing". */
        INPUT_EXPECTED,
        DURATION_EXPECTED,
        /** The duration is not a whole number of ticks, or out of range. */
        DURATION_INVALID,
        /** Not a calculation or a variable. */
        FIXED_NUMBER_EXPECTED,
        /** The lower limit is not below the upper one. The position is that of the lower one. */
        LIMITS_INVALID,
        /** Details: the word of the setting. */
        SETTING_REPEATED,
        /** Details: the word. */
        RESERVED_WORD,
        /** Details: the name. */
        NAME_IN_USE,
        /** Details: the color. */
        COLOR_IN_USE,
        /** Details: the name. */
        UNKNOWN_NAME,
        /** Details: the name. */
        READ_ONLY,
        NUMBER_EXPECTED,
        SWITCH_EXPECTED,
        DIFFERENT_TYPES,
        /** Details: the first word of the statement. */
        ONLY_OUTSIDE_IF,
        /** Details: the highest number of names. */
        TOO_MANY_NAMES,
        /** Details: the highest number of levels. */
        TOO_DEEP,

        /** Only while the program runs. */
        DIVISION_BY_ZERO,
        /** Only while the program runs. */
        RESULT_TOO_LARGE;

        /** Whether a program can have this problem while it runs. */
        public boolean isFault() {
            return this == DIVISION_BY_ZERO || this == RESULT_TOO_LARGE;
        }
    }

    public ProgramError {
        details = List.copyOf(details);
    }
}
