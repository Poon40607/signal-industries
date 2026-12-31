# 9. The programmable controller, its screen and its network packet

Status: accepted, 2026-12-30. The project owner chose that programs address devices by color only.

## Context

[ADR 8](0008-plc-language.md) describes programs. They need a block that connects them to the signals, a
way to edit them, and storage. This is the first screen and the first network packet of the mod. A
modified client can send any packet at any time.

## Decision

### One device, six cables

Each side of the block has a cable node of its own in the engine. The program is one device with a port
for every input and output on each of these six cables. Neighbouring blocks connect to the cable nodes, so
a new program with other channels does not touch any connection between blocks. The networks on
different sides stay separate, as for all devices ([ADR 5](0005-signal-blocks.md)).

`ProgramDevice` does this in `src/core`, so it is tested and measured without Minecraft.

### Programs share the work limit of the engine

A device can now declare how much work it does. A program counts one unit for each 8 words and symbols,
so that a unit takes about as long as the engine's other units. `mod` counts as 50 words. With numbers of
very different size it is far slower than everything else, and a program full of it took ten times longer
than what it was counted for. The measurements are in
[the benchmark](../benchmarks/signal-engine.md#programs).

If all programs together exceed the limit, the step is spread over several ticks. The simulation then
runs slower, and the game does not.

### Programs start half a second late

In its first step after loading, a controller would read 0 from sensors whose signal is still on its way.
A program that divides by such an input stopped at once, each time the world was loaded. A game test found
this. Programs now wait 10 steps before their first scan. This is shorter than the 20 ticks for which a
redstone output keeps its power after loading.

It is not a guarantee. A chunk can load later than that, and an input is also 0 when its sensor is broken.
Since M008, programs wait for their signals instead of for a fixed time, see [ADR 12](0012-lost-signals.md).

### The text is the saved state

The block entity saves the text with a version number, and compiles it when it is loaded. Data from
commands or damaged files can contain anything. Text that is too long is cut, and text with a mistake
is kept but does not run. Since M008 the values of variables, timers and
counters are saved as well, see [ADR 13](0013-saved-programs.md).

A broken controller keeps the program in its item, as an item component. Placing the item brings it back,
so programs can be moved and, in creative mode, copied.

### The screen gets the text once and then only numbers

Fabric's extended screen handler sends the text when the screen opens. Since M009 it is also sent when it changes, see
[ADR 14](0014-several-players.md). Status, signals and the place of a fault are menu data, which Minecraft sends only to players with the open screen and only when a value
changes.

### One packet, checked on the server

`ApplyProgramPayload` contains the id of the open menu, the number of the version that the player has
edited, and the text. There is no position in it, so a client cannot name another block. The server accepts
it only if all of these are true:

| Check | Reason |
|---|---|
| The text has at most 8192 characters | Checked while reading, before the text is stored |
| The player has this menu open and its block still exists | The screen may have been closed meanwhile |
| The player is near enough and may build | Vanilla rules for containers; adventure mode cannot edit |
| There are not too many requests, see [ADR 14](0014-several-players.md) | Compiling is the most expensive thing a client can ask for |
| Nobody has changed the program meanwhile | Two players would overwrite each other unseen |
| The text compiles | The editor checks this too, but a modified client does not |

Otherwise the old program keeps running. The player gets the reason in the last three cases.

## Consequences

- An invalid program cannot be saved as a draft. Closing the editor with unsaved changes asks first.
- If someone else changes the program, the player chooses one of the two versions. There is no merging. See [ADR 14](0014-several-players.md).
- The ids `programmable_controller`, `program` and `apply_program`, the property `status` and the words of
  the language are now part of saved worlds or of the network protocol.
- Protection mods that block the use of a block also protect the controller, because the screen opens
  through the normal click. The packet does not ask them again.
