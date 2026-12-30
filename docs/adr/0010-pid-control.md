# 10. PID control in the language

Status: accepted, 2026-12-30. The project owner chose statements of the language over a block of its own.

## Context

The brief asks for proportional control, PID control, a configurable sampling interval, limits of the
output, protection against integral windup, and filters for sensors. Programs already have inputs,
outputs, a checked editor and a limit on their work, so a second block would have repeated most of
that. The statements `filter` and `pid` are described in
[the language guide](../plc-language.md#hold-a-value-pid-and-filter).

## Decision

### The formulas

A PID calculates in every `every`-th scan. With the durations in scans:

```
error      = target - value
P          = gain * error
I          = I + P * every / integral
D          = gain * (last value - value) * derivative / every
result     = P + I + D, limited to the range
```

- The integral is stored in units of the result and not of the error. Changing the gain while the program
  runs therefore causes no jump from the part that has already been collected.
- D uses the value and not the error, so a new target causes no jump either.
- **Windup:** the integral grows only until the result reaches its limit, and not beyond. It can always
  shrink. In a simulated tank, an integral time of 10 seconds went 0.9% too far, and 28% without this
  rule. An earlier version skipped a whole step if it would have crossed the limit. The result could then
  stay below its limit for as long as the error was there.
- Settings that are missing switch their part off. `gain` alone is proportional control.

A filter is a low-pass of first order: in every scan, the distance to its input shrinks by
1 / (duration + 1). It starts at the first value and not at 0, or every start would look like a sudden
change. When the distance is below 0.01, which no signal can show, it takes over the input exactly.

Both use only the four basic operations, which Java defines exactly. The same inputs give the same
outputs on every computer.

### Time is counted in scans

This is the rule of [ADR 8](0008-plc-language.md). When the server is overloaded, signals, pumps that
react to them, and programs do not slow down by the same amount, so a control loop can then behave
differently than usual. Reading a clock instead would make results impossible to repeat in tests.

The default interval is 10 ticks, because the sensors measure as often. The tank measures in every tick,
but calculating more often made almost no difference in the simulation.

### Sleeping

A controller sleeps when a scan has changed nothing. If a calculation of a PID changed nothing, the PID is
at rest and no longer counts scans. It calculates again as soon as something changes. So a balanced
control loop needs no work, and the reaction after a rest is faster than the interval, never slower. The
test that compares sleeping programs with ones that never sleep covers both statements.

### New words are not reserved

ADR 8 expected that each new word could no longer be a name. That is avoided: `filter`, `pid` and the words
of their settings are recognized only in places where the first version of the language allowed no word.
All older programs keep their meaning, and the version of the saved data stays 1.

## Consequences

- The block, the screen, the packet and the saved data did not change.
- The integral and the filter are lost when the chunk is loaded again, like all variables. Since M008 they are
  saved, see [ADR 13](0013-saved-programs.md).
- A machine that works in only one direction cannot correct what the integral did too much. If nothing
  takes water from a tank, `gain` alone is the better choice. The guide says so.
- There is no automatic tuning, and no switch between manual and automatic control. Manual overrides
  belong to M007.
- A PID costs no more time per word than other statements, so it needs no weight of its own
  ([measurements](../benchmarks/signal-engine.md#programs)).
