# 14. Several players on one server

Status: accepted, 2026-12-31. The project owner chose that a player decides when someone else has changed the same program,
and a supported size of 10 players and 1,000 devices.

## Context

Until now, one player at a time had used the mod, and always with a client that ran on the same code as the server. A test with a
dedicated server and two real clients showed what goes wrong with more than one:

| Observed with the old code | Cause |
|---|---|
| Alice's name for a lamp was gone after Bob had changed its limit | "Save" sent every field of a device |
| Bob's editor still showed the old program, and his own text was refused | The text was sent only when the screen opened |
| On a server with 5 ticks per second, 3 of 6 saves were refused as "too fast" | The server counted its own ticks, and the client counted others |
| Bob switched on a device in the spawn protection, from a terminal outside | Minecraft protects blocks from clicks, but nobody asked it about distant devices |
| A client without the mod entered the world and saw wrong blocks, or got a list of technical names | Nobody checked it |
| While a player built in a large plant, all programs ran at 72% of their speed | One step of the signals did not fit into the work limit of a tick |

## Decision

### A request contains only what the player has changed

`DeviceChange` has one optional value for each setting. The server adds the missing ones from the settings that the device has
at this moment, and checks the limits after that, because two halves that are fine alone can be impossible together. If two
players change the same setting, the last one counts.

In the open screen, everything that the player has not touched follows the server. This includes what the player has just
saved.

### The player decides about programs

A program is one text, and half of one player's text with half of another's rarely works. So there is no merging. When a
program changes, the server sends it to every player who has this controller open (`ProgramPayload`).

- Someone who has not typed anything sees the new program at once.
- Someone who has typed keeps the text and gets two buttons, "Load Their Version" and "Overwrite". "Save and Run" and Ctrl+S
  do nothing until then, so that nobody overwrites a program by habit.

"Overwrite" names the version that the player knows. If the program has changed once more in the meantime, the server refuses and
the player decides again.

| Alternative | Why not |
|---|---|
| Only one player can open the editor | A player who leaves the screen open would lock out everyone else |
| The last one wins | Work gets lost without anyone noticing |

### The limit for requests measures time

Each player may send 3 requests at once and then one every 500 ms, for all screens together. Before, it was one every 10 ticks.
That is the same average on a healthy server, but on a slow one a tick takes longer, and players do not click more slowly.

A screen sends the next request only after the answer to the last one, and at the earliest after 15 ticks of the client. A
connection can delay a request and not the next one, so two can arrive at almost the same time. The 3 requests at once allow for
that. `RequestLimitTest` checks that a screen is never refused, whatever the delays are.

### Clients without the mod do not get in

`ProtocolPayload` is a packet that nobody sends. A client that can receive it has the mod, and Fabric tells the server so before
the player joins. All others see "This server needs the mod Signal Industries" with the version. The check runs before
Fabric's own comparison of blocks and items, whose message does not name the mod.

The id of the packet contains a number. It has to change whenever a packet, a menu, a block or an item changes, so that
different versions of the mod do not meet.

### Protected areas count for distant devices

Before the server changes a device, it asks `ServerLevel.mayInteract`, as Minecraft does for a click. That covers the spawn
protection and the world border. The dashboard is not checked, because it belongs to the terminal.

### Building does not slow down the programs

The signal engine does a limited amount of work per tick, and a step that needs more goes on in the next tick. Until now the limit
was 10,000 units. In a plant of the supported size, one step takes about 4,700 units while nobody builds, and up to 13,000
when someone places a cable. With a player who built all the time, all programs and timers of the dimension ran at 72% of
their speed, and no message said so. The limit is 20,000 now.

A higher limit costs nothing while there is no work. It only allows a longer tick when a very large plant is loaded or cut.

## Consequences

- The server and all clients have to be updated together. Worlds do not change.
- Players without operator rights cannot control devices in the spawn protection any more.
- Whoever may build at a cable can still send signals into a protected area through it. The signal does not know who has built
  its source.
- Protection mods are still asked only when a player opens a screen. Fabric has no common question for distant blocks.
- An open editor costs one packet with the whole text for each saved program, at most 24 kB.
- "Overwrite" and "Load Their Version" throw one of the two texts away for good.

[The measurements](../benchmarks/multiplayer.md) show what ten players cost.
