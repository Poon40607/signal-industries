package dev.signalindustries.core.plc;

import dev.signalindustries.core.signal.AnalogSignal;
import java.util.List;

/** An instruction of a program. Each one runs at most once per scan, because there are no loops. */
sealed interface Statement {
    void run(ProgramRun run);

    static void runAll(List<Statement> statements, ProgramRun run) {
        for (Statement statement : statements) {
            statement.run(run);
        }
    }

    record SetNumber(int slot, Expression.OfNumber value) implements Statement {
        @Override
        public void run(ProgramRun run) {
            run.numbers[slot] = value.value(run);
        }
    }

    /** Stores what is really sent, so reading an output gives the rounded and limited value. */
    record SetOutput(int slot, Expression.OfNumber value) implements Statement {
        @Override
        public void run(ProgramRun run) {
            run.numbers[slot] = Math.clamp(Math.round(value.value(run)), AnalogSignal.MIN_VALUE, AnalogSignal.MAX_VALUE);
        }
    }

    record SetSwitch(int slot, Expression.OfSwitch value) implements Statement {
        @Override
        public void run(ProgramRun run) {
            run.switches[slot] = value.value(run);
        }
    }

    record Branch(Expression.OfSwitch condition, List<Statement> body) {
    }

    /** Runs the first branch whose condition is on. */
    record If(List<Branch> branches, List<Statement> otherwise) implements Statement {
        @Override
        public void run(ProgramRun run) {
            for (Branch branch : branches) {
                if (branch.condition.value(run)) {
                    runAll(branch.body, run);
                    return;
                }
            }
            runAll(otherwise, run);
        }
    }

    /**
     * On once the condition has been on for the whole duration.
     *
     * @param timer index in {@link ProgramRun#timers}
     * @param slot the switch that shows the result
     */
    record Timer(int timer, int slot, Expression.OfSwitch condition, int duration) implements Statement {
        @Override
        public void run(ProgramRun run) {
            run.timers[timer] = condition.value(run) ? Math.min(run.timers[timer] + 1, duration) : ProgramRun.TIMER_OFF;
            run.switches[slot] = run.timers[timer] == duration;
        }
    }

    /**
     * Counts how often a condition turns on. While the reset condition is on, the count is 0.
     *
     * @param counter index in {@link ProgramRun#counters}
     * @param slot the number that holds the count
     */
    record Counter(int counter, int slot, Expression.OfSwitch condition, Expression.OfSwitch reset) implements Statement {
        @Override
        public void run(ProgramRun run) {
            boolean on = condition.value(run);
            if (reset.value(run)) {
                run.numbers[slot] = 0;
            } else if (on && !run.counters[counter]) {
                run.numbers[slot]++;
            }
            run.counters[counter] = on;
        }
    }

    /**
     * Follows a value slowly, so that short jumps disappear (a low-pass filter of first order).
     *
     * @param slot the number that holds the result; not a number until the first scan
     * @param duration in scans; after a jump of the value, about a third of it is left after this time
     * @param name its position is where a fault is reported
     */
    record Filter(int slot, Expression.OfNumber value, int duration, Token name) implements Statement {
        /** Too close to be seen in a signal. Without it, the result would approach the value for minutes. */
        static final double CLOSE_ENOUGH = 0.01;

        @Override
        public void run(ProgramRun run) {
            double input = value.value(run);
            double before = run.numbers[slot];
            double result = Double.isNaN(before) ? input : before + (input - before) / (duration + 1.0);
            if (!Double.isFinite(result)) {
                throw new Expression.Fault(ProgramError.Kind.RESULT_TOO_LARGE, name);
            }
            run.numbers[slot] = Math.abs(input - result) < CLOSE_ENOUGH ? input : result;
        }
    }

    /**
     * Moves a value to a target: a PID controller. The formulas are in docs/adr/0010-pid-control.md.
     *
     * <p>It calculates only in every {@code interval}-th scan. If that changed nothing, it is at rest: it
     * then calculates in every scan, until something changes again. The controller can sleep meanwhile.
     *
     * @param pid index in {@link ProgramRun#integrals}, {@link ProgramRun#lastValues} and {@link ProgramRun#waits}
     * @param slot the number that holds the result
     * @param integral the integral time in scans, or {@link #OFF}
     * @param derivative the derivative time in scans, or {@link #OFF}
     * @param name its position is where a fault is reported
     */
    record Pid(int pid, int slot, Expression.OfNumber value, Expression.OfNumber target, Expression.OfNumber gain,
               int integral, int derivative, double lower, double upper, int interval,
               Expression.OfSwitch reset, Token name) implements Statement {
        static final int OFF = 0;

        @Override
        public void run(ProgramRun run) {
            if (reset.value(run)) {
                run.integrals[pid] = 0;
                run.lastValues[pid] = Double.NaN;
                run.waits[pid] = 0;
                run.numbers[slot] = lower;
            } else if (run.waits[pid] > 1) {
                run.waits[pid]--;
            } else {
                run.waits[pid] = calculate(run) ? interval : 0;
            }
        }

        /** Returns whether anything has changed. */
        private boolean calculate(ProgramRun run) {
            double measured = value.value(run);
            double strength = gain.value(run);
            double proportional = strength * (target.value(run) - measured);

            // From the value and not from the error, so that a new target does not cause a jump.
            double last = run.lastValues[pid];
            double braking = derivative == OFF || Double.isNaN(last) ? 0
                : strength * (last - measured) * derivative / interval;

            double sumBefore = run.integrals[pid];
            double sum = integral == OFF ? 0 : sumBefore + proportional * interval / integral;
            double result = proportional + sum + braking;
            if (!Double.isFinite(result)) {
                throw new Expression.Fault(ProgramError.Kind.RESULT_TOO_LARGE, name);
            }
            // Beyond a limit, more of the same would have no effect now and would take time to undo later.
            if (result > upper && sum > sumBefore) {
                sum = Math.max(sumBefore, upper - proportional - braking);
            } else if (result < lower && sum < sumBefore) {
                sum = Math.min(sumBefore, lower - proportional - braking);
            }
            result = Math.clamp(proportional + sum + braking, lower, upper);

            boolean changed = result != run.numbers[slot] || sum != sumBefore
                || derivative != OFF && measured != last;
            run.integrals[pid] = sum;
            if (derivative != OFF) {
                run.lastValues[pid] = measured;
            }
            run.numbers[slot] = result;
            return changed;
        }
    }
}
