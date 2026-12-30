package dev.signalindustries.core.plc;

import java.util.List;

/** Thrown when a text is not a valid program. */
public final class ProgramException extends Exception {
    private static final long serialVersionUID = 1L;

    private final transient ProgramError error;

    ProgramException(ProgramError.Kind kind, int line, int column, String... details) {
        super(kind + " in line " + line + ", column " + column + " " + List.of(details));
        this.error = new ProgramError(kind, line, column, List.of(details));
    }

    ProgramException(ProgramError.Kind kind, Token token, String... details) {
        this(kind, token.line(), token.column(), details);
    }

    public ProgramError error() {
        return error;
    }
}
