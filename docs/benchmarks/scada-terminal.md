# Measurement: the terminal in a large plant

What a terminal costs the server, and how much it sends to a player. It decided whether the limits in
`LevelSignals` and `TerminalBlockEntity` can stay as planned. They stayed.

This was a temporary game test in a real server world and not a benchmark that is part of the project. It used the
factory of [the engine benchmark](signal-engine.md) with real blocks, and the same computer. The two runs
came directly after each other. Other programs were running, so read the times as rough values.

## Results of 2026-12-30

Medians of the first and the second run:

| | 10,000 cables, 500 devices | 20,000 cables, 1,000 devices |
|---|---|---|
| Search, 2,000 blocks (the limit per tick) | 1.07 and 1.01 ms | 0.95 and 1.01 ms |
| Search, whole plant | 6.1 and 5.8 ms, over 6 ticks | 10.4 and 12.0 ms, over 11 ticks |
| Read all devices, no limits set | 79 and 76 µs | 169 and 164 µs |
| Read all devices, all with limits | 161 and 149 µs | 302 and 362 µs |
| Find out what an open screen does not know yet | 15 and 10 µs | 23 and 26 µs |

A terminal reads its devices every 10 ticks. It searches only after signal blocks were added or removed
somewhere in the dimension, and at most every 2 seconds.

| Packet, before Minecraft compresses it | 500 devices | 1,000 devices |
|---|---|---|
| Opening the screen, no settings | 12 kB | 24 kB |
| Opening the screen, long names, 100 alarms, 6 graphs | 40 kB | 67 kB |
| Every 10 ticks, nothing changed | 7 bytes | 7 bytes |
| Every 10 ticks, all signals and the alarms changed | 13 kB | 16 kB |

Since M010, each of these packets has one more byte, and a new setting sends only its device and not the list.

Compressed in the same way as Minecraft does it, these are 15 to 35% of the size, except for the smallest one.

## What the results mean

- A search takes about 2% of a tick for a few ticks. All terminals of a dimension share the limit, so many
  terminals make the lists later and not the ticks longer.
- Reading 1,000 devices takes less than 1% of a tick, in every tenth tick.

## Limitations

- Single search steps took up to 120 ms. In the second run, the log of the JVM shows that it stopped the whole
  server for up to 140 ms at a time, mostly for garbage collection. The test had just built two factories and
  repeated the search 300 times in a row, which a terminal never does. Normal play was not measured.
- The time for drawing the screen in the client was not measured here, but [later](release.md#drawing-in-a-real-client).
- One terminal and no players. Each player with an open screen gets packets of their own.
