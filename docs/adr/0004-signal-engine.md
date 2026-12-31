# 4. Signal engine: networks, steps and bounded work

Status: accepted, 2026-12-30

## Context

The brief asks for a graph of cables and devices with analog and digital signals on several
channels. Cycles must behave deterministically, propagation must not recurse without limit, and the
work per game tick must be bounded.

## Decision

### A network has one value per channel

Connected nodes form a network, found by breadth-first search. Each of its 16 channels carries the
strongest value that any output drives, or 0. There is no loss over distance. Values are not passed
from cable to cable, so a ring of cables cannot circulate or keep alive a signal.

The strongest value was chosen because the result does not depend on the order of the outputs. It
matches redstone, and for digital signals it acts as OR.

### Time advances in steps

A device reads the values of the current step. What it writes reaches the network in the next step
and stays there until it writes something else or is removed. Each pass through a device therefore
takes exactly one step, which defines feedback loops:

- An inverter wired to itself toggles every step.
- An OR gate wired to itself remembers a pulse.
- A chain of `n` devices delays a signal by `n` steps.

The order in which devices run within a step cannot affect the signals.

### Overload slows time and does not change results

`tick(maxWork)` is meant to be called once per game tick and starts at most one step. If the limit
is reached, the step continues in the next call. Edits made in the meantime wait for the next step,
so frequent edits cannot keep a step from finishing. While a step is unfinished, `signal()` may
return a mix of old and new values; devices never see that mix.

The limit counts nodes, connections and ports. It cannot limit the time that a device's own logic
takes, so programs need their own execution limit. They got one in
[ADR 9](0009-programmable-controller.md).

### Topology changes rebuild only the affected networks

Replaced by [ADR 7](0007-regions-in-signal-networks.md), which rebuilds only parts of a network.

An edit marks the networks it touches as stale. All edits of a tick share one rebuild, so loading a
chunk full of cables costs one search and not one per cable. An extra connection inside a network
costs nothing.

### Conversions

- Digital: on is written as 65535, and 32768 or more reads as on.
- Redstone: rounds up, so only a signal of exactly 0 turns redstone off. A round trip from redstone
  to analog and back returns the original level.

## Measurements

One thread, Java 21, on the development machine, 2026-12-30. Median times of the first version of the
engine, with cables only. Later results, with devices, are in
[the benchmark](../benchmarks/signal-engine.md).

| Case | Time per step |
|---|---|
| Idle, 10,000 cables and 1,000 devices | 0.1 µs |
| Cable added to and removed from a 1,000-cable network | 33 µs |
| The same with 10,000 cables | 0.4 ms |
| The same with 100,000 cables | 3.9 ms |
| 1,000 inverters, all toggling | 0.11 ms |
| 1,000 changing sensors on one network | 0.05 ms |
| 100,000-cable rebuild with `maxWork` 10,000 | 40 ticks of about 0.08 ms |

A game tick has 50 ms. This does not justify faster but more complex methods, such as merging small
networks into large ones or dynamic connectivity structures.

The stress test behind ADR 7 later showed what this table hides: with 10,000 cables and 500 devices,
one change exceeds the work limit of a tick five times over.

## Consequences

- The engine does not know about blocks or chunks. M003 has to turn block changes, chunk loads and
  chunk unloads into edits, and use one engine per dimension. A `maxWork` of 10,000 is a reasonable
  start. Since M009 it is 20,000, see [ADR 14](0014-several-players.md).
- A cable in an unloaded chunk is the same as a removed cable. Signals that depended on it drop to
  0. Since M008 they have no signal instead, see [ADR 12](0012-lost-signals.md).
- All networks of an engine share the limit, so one enormous network delays the others while it is
  rebuilt. If that becomes a problem, M003 can limit the size of a network.
- Networks are derived data and need not be saved. The last value of each output does matter for
  feedback loops that store something, such as the OR gate above. Since M008 it is saved, see
  [ADR 13](0013-saved-programs.md).
- An exception in a device leaves the engine usable, but reaches the caller of `tick`. What to do
  with the faulty device was decided in M008: it is switched off alone, see [ADR 12](0012-lost-signals.md).
