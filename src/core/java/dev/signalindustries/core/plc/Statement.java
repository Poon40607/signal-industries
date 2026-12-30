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
}
