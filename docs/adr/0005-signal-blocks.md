# 5. Cables and device ports in the world

Status: accepted, 2026-12-30. The project owner chose that cables join every neighbour.

## Context

[ADR 4](0004-signal-engine.md) describes an engine that knows nothing about blocks. M003 has to
connect it to the world: placing and breaking blocks, pistons, commands, and chunks that load and
unload. The brief asks for several channels per cable and for devices with ports.

## Decision

### The blocks are the source of truth

`LevelSignals` keeps one engine per dimension and an index of the signal blocks in loaded chunks. It
is filled from `onPlace`, `onRemove` and the chunk events of Fabric API. Nothing about networks is
saved, so a saved network cannot disagree with the blocks.

Neighbours are looked up in the index and never in the level. Asking the level about a position in
an unloaded chunk loads that chunk. Inside the chunk load event it even hangs the server, which one
of the deliberately planted bugs confirmed.

### Cables join every signal block next to them

This is simple to build with and to explain. Two lines that must stay apart need one block of space
between them, or different channels on the same cable. The six connection properties of the cable
are only its shape; the index decides what is connected.

### Channels are dye colors

Every cable carries all 16 channels. A device uses one of them, shown by a colored marker, and white
is the default. Using a dye on the device selects its channel. The dye is not consumed, because it
serves as a tool here.

### Each side of a device is a separate port

A device never joins the networks on its different sides. Otherwise a sensor between two machines
would silently connect them. A device can touch another device without a cable.

### Level and channel are block states

Both fit into 16 * 16 states, so M003 still needs no block entities, packets or save format of its
own. This changes the expectation in ADR 3: block entities arrive with the first device that has to
store more than this.

### Redstone changes go through a block tick

The engine does not change blocks itself. The redstone output schedules a block tick, because
Minecraft runs those only where the neighbouring chunks are loaded too. A change at a source shows
at the output two ticks later, whatever the length of the cable.

After loading, an output keeps its saved level for up to 20 of its own block ticks while no signal
arrives. A long line can span chunks that load at different times, and without this delay its output
would switch off until the chunk with the source is there.

## Consequences

- "Loaded" means that the chunk is in the server's memory. Minecraft keeps a margin of 13 chunks
  around a chunk that is fully active. Blocks in this margin do not tick, but they stay connected
  and keep their last level. Beyond it, a source disappears and its signal drops to 0.
- A line longer than the loaded area is cut. Since M008, the devices behind it notice that, see
  [ADR 12](0012-lost-signals.md).
- `/tick freeze` also stops the signals.
- Cables have no size limit. Work per tick is limited by the engine, as described in ADR 4.
- The ids `signal_cable` and `redstone_output`, the property `channel` and the color names are now
  part of saved worlds. Test blocks saved by M001 have no channel and load as white.
