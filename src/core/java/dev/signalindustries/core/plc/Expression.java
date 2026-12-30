package dev.signalindustries.core.plc;

import dev.signalindustries.core.signal.AnalogSignal;
import java.util.List;

/**
 * A part of a program that has a value. There is one kind for numbers and one for switches, so an
 * expression with wrong types cannot be built. Evaluation has no side effects.
 *
 * <p>Long chains such as {@code a + b + c} are lists and not trees. The depth of a tree is therefore
 * limited by {@link Program#MAX_DEPTH}, and evaluating it cannot overflow the stack.
 */
sealed interface Expression {
    sealed interface OfNumber extends Expression {
        double value(ProgramRun run);
    }

    sealed interface OfSwitch extends Expression {
        boolean value(ProgramRun run);
    }

    enum Operator { ADD, SUBTRACT, MULTIPLY, DIVIDE, MODULO }

    enum Comparison { LESS, LESS_OR_EQUAL, GREATER, GREATER_OR_EQUAL, EQUAL, NOT_EQUAL }

    record NumberConstant(double constant) implements OfNumber {
        @Override
        public double value(ProgramRun run) {
            return constant;
        }
    }

    record NumberVariable(int slot) implements OfNumber {
        @Override
        public double value(ProgramRun run) {
            return run.numbers[slot];
        }
    }

    /** An input or output. It is a number that can also be used as a switch, see {@link IsOn}. */
    record Signal(int slot) implements OfNumber {
        @Override
        public double value(ProgramRun run) {
            return run.numbers[slot];
        }
    }

    record Negative(OfNumber operand) implements OfNumber {
        @Override
        public double value(ProgramRun run) {
            return -operand.value(run);
        }
    }

    /** @param operator the position of its symbol is where a fault is reported */
    record Term(Operator operator, OfNumber operand, Token symbol) {
    }

    /** Applies the terms from left to right. All of them have the same precedence. */
    record Calculation(OfNumber first, List<Term> terms) implements OfNumber {
        @Override
        public double value(ProgramRun run) {
            double result = first.value(run);
            for (Term term : terms) {
                double operand = term.operand.value(run);
                if (operand == 0 && (term.operator == Operator.DIVIDE || term.operator == Operator.MODULO)) {
                    throw new Fault(ProgramError.Kind.DIVISION_BY_ZERO, term.symbol);
                }
                result = switch (term.operator) {
                    case ADD -> result + operand;
                    case SUBTRACT -> result - operand;
                    case MULTIPLY -> result * operand;
                    case DIVIDE -> result / operand;
                    case MODULO -> modulo(result, operand);
                };
                if (!Double.isFinite(result)) {
                    throw new Fault(ProgramError.Kind.RESULT_TOO_LARGE, term.symbol);
                }
            }
            return result;
        }

        /** The result has the sign of the divisor, so counting down wraps around as well: -1 mod 10 is 9. */
        private static double modulo(double value, double divisor) {
            double remainder = value % divisor;
            return remainder != 0 && remainder < 0 != divisor < 0 ? remainder + divisor : remainder;
        }
    }

    /** Turns {@code on} into the strongest signal, as {@link AnalogSignal#digital} does. */
    record SwitchAsSignal(OfSwitch operand) implements OfNumber {
        @Override
        public double value(ProgramRun run) {
            return operand.value(run) ? AnalogSignal.MAX_VALUE : AnalogSignal.MIN_VALUE;
        }
    }

    record SwitchConstant(boolean constant) implements OfSwitch {
        @Override
        public boolean value(ProgramRun run) {
            return constant;
        }
    }

    record SwitchVariable(int slot) implements OfSwitch {
        @Override
        public boolean value(ProgramRun run) {
            return run.switches[slot];
        }
    }

    /** Reads a signal in the same way as {@link AnalogSignal#isOn}. */
    record IsOn(Signal signal) implements OfSwitch {
        @Override
        public boolean value(ProgramRun run) {
            return signal.value(run) >= AnalogSignal.DIGITAL_THRESHOLD;
        }
    }

    /** @param input index in {@link Program#inputs} */
    record Missing(int input) implements OfSwitch {
        @Override
        public boolean value(ProgramRun run) {
            return run.received[input].isLost();
        }
    }

    record Not(OfSwitch operand) implements OfSwitch {
        @Override
        public boolean value(ProgramRun run) {
            return !operand.value(run);
        }
    }

    /** Stops at the first operand that is off. */
    record And(List<OfSwitch> operands) implements OfSwitch {
        @Override
        public boolean value(ProgramRun run) {
            for (OfSwitch operand : operands) {
                if (!operand.value(run)) {
                    return false;
                }
            }
            return true;
        }
    }

    /** Stops at the first operand that is on. */
    record Or(List<OfSwitch> operands) implements OfSwitch {
        @Override
        public boolean value(ProgramRun run) {
            for (OfSwitch operand : operands) {
                if (operand.value(run)) {
                    return true;
                }
            }
            return false;
        }
    }

    record NumberComparison(Comparison comparison, OfNumber left, OfNumber right) implements OfSwitch {
        @Override
        public boolean value(ProgramRun run) {
            double a = left.value(run);
            double b = right.value(run);
            return switch (comparison) {
                case LESS -> a < b;
                case LESS_OR_EQUAL -> a <= b;
                case GREATER -> a > b;
                case GREATER_OR_EQUAL -> a >= b;
                case EQUAL -> a == b;
                case NOT_EQUAL -> a != b;
            };
        }
    }

    record SwitchComparison(OfSwitch left, OfSwitch right, boolean equal) implements OfSwitch {
        @Override
        public boolean value(ProgramRun run) {
            return (left.value(run) == right.value(run)) == equal;
        }
    }

    /** Ends the current scan. {@link ProgramRun} catches it, so it never leaves this package. */
    final class Fault extends RuntimeException {
        private static final long serialVersionUID = 1L;

        final transient ProgramError error;

        Fault(ProgramError.Kind kind, Token position) {
            // No stack trace, because collecting it is slow and programs may cause many faults.
            super(kind.name(), null, false, false);
            error = new ProgramError(kind, position.line(), position.column(), List.of());
        }
    }
}
