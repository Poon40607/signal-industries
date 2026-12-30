# 13. Programs continue after loading

Status: accepted, 2026-12-30.

## Context

Only the text of a program was saved. Whenever its chunk was loaded, variables, timers, counters, filters and PID
controllers started from the beginning. A tank then lost its level for a while, a counter forgot its count, and a
program that a fault had stopped ran again. Feedback loops between controllers also started from 0.

## Decision

### What is saved

`ProgramState` contains everything that one scan leaves for the next: numbers, switches, timers, the conditions of
counters, the integral and last value of each PID, which inputs were lost, and the fault. The outputs are among the
numbers.

Feedback loops need nothing else. Only controllers have inputs and outputs, so every loop passes through at least one,
and its saved outputs start the loop again where it was.

"Save and Run" still starts from the beginning. The item of a broken controller keeps only the text, because the
values belong to the place where the machine stood.

### By name, not by position

The values are saved under the names from the program. The compiler numbers its variables, but a later version of the mod
may number them differently, and would then give the integral of one PID to another one.

Reading accepts everything. Names that the program does not have are ignored, and impossible values are replaced
by the first value of a new program. Commands such as `/data merge block` can write anything there.

### At the right moment

Minecraft saves only chunks that are marked as changed. It does not see what the engine does, and marking a chunk in
every tick would make Minecraft write it again and again. So the values are compared only when it matters:

- before the world is saved (Fabric's `ServerLifecycleEvents.BEFORE_SAVE`)
- when a chunk is unloaded

A chunk is marked only if a program in it has other values than when it was marked the last time. The values are not
compared with those that were written last. Minecraft also asks a block for its data without saving the chunk, for example
for `/data get block`, and the values would then count as saved and get lost.

Fabric reports a chunk as unloaded *before* Minecraft saves it, and `LevelSignals` removes its parts then. The running program
therefore belongs to the block entity, which still exists while the chunk is written. The part only connects it with the
cables.

### After loading

A program does not run until its inputs have arrived ([ADR 12](0012-lost-signals.md)). Until then it sends its saved
outputs, so the machines behind it do not notice the reload. An input that was already lost is still lost, so a paused program
does not run for 5 seconds with an old value.

### Versions

| Data | Version | Reading an older version |
|---|---|---|
| Controller | 2 | The program starts from the beginning |
| Settings of devices | 2 | Machines without a signal switch off, as before |
| Terminal | 2 | It learns the devices that it has to miss when it finds them |

Each of the older versions can still be loaded, and tests cover that.

## Consequences

- After a crash, programs continue with the values of the last save, like everything else in the world.
- A program stopped by a fault stays stopped after a restart, until a player saves it again. Before, reloading the chunk
  was an accidental way to start it.
- The time in an unloaded chunk does not count. A timer of a minute needs a minute in a loaded chunk.
- A world that was saved with this version loses the values, but not the programs, in an older version of the mod.
