package dev.signalindustries.core.plc;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Everything that a running program has to remember when its chunk is not loaded. The keys are the names
 * in the program, so that another version of the mod can use it as well. See docs/adr/0013-saved-programs.md.
 *
 * @param numbers inputs, outputs, number variables, counts, filters and PID results
 * @param switches switch variables and the results of timers
 * @param timers for how many scans each condition has been on, or -1
 * @param counters whether the condition of each counter was on
 * @param lostInputs those that had no signal
 */
public record ProgramState(Map<String, Double> numbers, Map<String, Boolean> switches, Map<String, Integer> timers,
                           Map<String, Boolean> counters, Map<String, Pid> pids, Set<String> lostInputs,
                           Optional<ProgramError> fault) {
    /** @param lastValue not a number if there is none */
    public record Pid(double integral, double lastValue, int scansToWait) {
    }
}
