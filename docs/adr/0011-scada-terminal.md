# 11. The SCADA terminal

Status: accepted, 2026-12-30. The project owner chose a block connected by cable, access to the whole plant,
manual signals that last until someone switches them off, and access for everyone who may build.

## Context

The brief asks for device discovery, live monitoring, machine status, alarms with a history, manual
overrides and dashboards. Until now, the only way to see what a plant does was to click each block.
[The guide](../scada-terminal.md) describes the result for players.

## Decision

### Finding devices

The search starts at the terminal and goes from block to block in the index of `LevelSignals`. It also passes
through devices, although these do not pass signals on. So "the plant" is everything that is joined by
ports, and it can be larger than one network of the engine.

- The index contains only loaded chunks, so a search never loads one.
- All searches of a dimension share 2,000 blocks per tick. That takes about 1 ms
  ([measurement](../benchmarks/scada-terminal.md)).
- `LevelSignals` counts how often signal blocks were added or removed. A terminal searches again when this
  number has changed, at most every 2 seconds. Most of these searches find the same list as before, and
  then nothing is sent to players.
- A list has at most 1,000 devices, which limits the time for reading them and the size of a packet.

The terminal has a separate cable node on each side, like the controller, so it does not join networks. Both
now share this in `SideCables`.

### Reading a device without asking the level

The search returns parts of the index (`ObservedPart`) and not blocks. A part knows its block, channel, signal
and status itself. It must not ask the level: Minecraft keeps chunks around loaded ones in memory, and
their parts stay in the index, but asking the level for such a block loads the chunk completely. An earlier
version did ask, and the game test with a partly unloaded plant showed it.

### Settings belong to the device

Name, limits and manual signal are saved per dimension, by position, in `signal_industries_devices.dat`.

| Alternative | Why not |
|---|---|
| In the terminal | A manual signal would end when the terminal is broken or its chunk is not loaded, and two terminals could disagree |
| In each device | Most devices have no block entity, and all worlds would get them only for this |

The settings are removed with the block. When a chunk loads, settings without a device are removed too, because
other programs can edit worlds, and after a crash the chunk can be older than this file.

The dashboard and the alarms belong to the terminal and are saved in its block entity. The graphs are not saved.

### Where a manual signal acts

It replaces the signal where it enters or leaves the device, in `DevicePart`. A pump cannot tell a manual
signal from one of a program, so the devices need no code for it. A sensor sends the manual signal,
but its own display and comparator output keep the real value. A tank would otherwise show a wrong water level.

Controllers cannot be overridden, because they have no single signal. A stopped machine is safer to
control at the machine itself.

### Alarms

Limits are checked every 10 ticks, as often as sensors measure. An alarm ends only when the signal is back inside
by 655, about 1% of the scale, or by a quarter of the range if that is less. New limits have no such margin,
because the player has just decided what is normal.

The position of a terminal decides in which of the 10 ticks it works (since M009). Terminals that were loaded together would
otherwise all read their devices in the same tick, see [the measurements](../benchmarks/multiplayer.md).

An alarm of a device that is not loaded goes on. After loading, the device is found again only by the next
search, so an alarm ends as "removed" only if the device was loaded when the search began, and is loaded but
not connected when it ends. Without this rule, the same alarm would end and start again after a reload.

### Packets

The size of a plant is not fixed, so vanilla's menu data cannot carry it. `TerminalUpdatePayload` has five
optional parts: the list, devices of this list with new settings, the graphs, the alarms, and the changed readings. The first
packet has everything, and later ones only what this player does not know yet. A plant in which nothing changes costs 8 bytes
every 10 ticks, and only while the screen is open. Until M010, one new setting sent the whole list again, see
[ADR 15](0015-first-release.md).

The two requests of a client follow the rules of [ADR 9](0009-programmable-controller.md): the menu is open, the
player is near and may build, and there are not too many requests, now counted for all screens
together. In addition:

| Check | Reason |
|---|---|
| The device is in the list of this terminal | A client could otherwise control any position in the dimension |
| The numbers are in range and the limits in order | Other parts of the mod rely on it |
| A name has at most 32 characters while it is read, and control characters are removed | It is saved and sent to other players |
| The dashboard has room | Its size limits the graphs that are sent |
| Minecraft lets the player change something at the place of the device (since M009) | The spawn protection would otherwise end at the next terminal, see [ADR 14](0014-several-players.md) |

## Consequences

- Whoever may build next to one terminal controls the whole plant, except for devices in the spawn protection. Protection
  mods are asked when a player opens the terminal, and not for each remote device.
- Settings are bound to a position. A device that is broken or pushed by a piston loses them.
- A PID program does not know that its pump is in manual mode, so its integral runs to its limit. The guide says so.
- The history is sent completely when an alarm starts or ends, about 8 kB with 100 long entries.
- The id `scada_terminal`, its property `alarm`, the packets, the order of the values in `Alarm` and `Status`, and the file
  with the settings are now part of saved worlds or of the network protocol.
- There are no alarms for missing devices and no safe shutdown yet. Both came with M008, see
  [ADR 12](0012-lost-signals.md). It also replaced the rule for alarms of devices that are not loaded.
