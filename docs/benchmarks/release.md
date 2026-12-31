# Measurement: before the first release

What the mod costs in the parts that [the engine](signal-engine.md), [the terminal](scada-terminal.md) and
[ten players](multiplayer.md) do not cover. All results are from 2026-12-31, on an Intel Core i5-8400 with Windows 11 and Java 21.

## A thousand machines at work

`ManyMachinesGameTest` is part of `gradlew runGameTest` and writes these times into the log. 360 pumps move the water of 360 tanks around in
circles without a pause, next to 190 sensors.

| | Average | 99 of 100 ticks | Longest |
|---|---|---|---|
| Whole dimension | 1.07 ms | 1.98 ms | 17.00 ms |

A tick has 50 ms. The longest tick contained a garbage collection of 14.48 ms. No water got lost, and no pump stopped.

## Drawing in a real client

A client in a window of 1280 x 720 with GUI scale 2, without a frame limit, in its own world with 1,000 devices. All of them have names,
and the dashboard shows 6 graphs. Each page was open for 7 seconds. The time covers the whole frame, with the
world behind the screen. At 60 frames per second, a frame has 16.7 ms.

| | Average | 99 of 100 frames | Longest |
|---|---|---|---|
| Empty world | 0.81 ms | 2.17 ms | 12.93 ms |
| 1,000 devices in the world | 0.90 ms | 2.37 ms | 36.19 ms |
| Dashboard with 6 graphs | 3.96 ms | 5.59 ms | 11.92 ms |
| List of devices | 2.40 ms | 3.75 ms | 10.67 ms |
| End of the list | 2.99 ms | 4.76 ms | 21.56 ms |
| One device selected | 3.78 ms | 5.43 ms | 12.45 ms |
| Alarms | 2.74 ms | 4.45 ms | 9.42 ms |

When the settings of one device change, the client needs 0.33 ms to update the list. The world and the server ran in the same
program, so the longest frames are not only from drawing. The client was controlled by a temporary script that is not in the repository.

## Memory

A plant with 4,000 cables, 400 devices, 80 of them controllers, and 5 terminals was loaded and unloaded 100 times on a test server.

| After | Used memory |
|---|---|
| 10 times | 278.2 MB |
| 50 times | 278.5 MB |
| 100 times | 278.7 MB |

200 ticks after the last time, nothing of the plant was left in memory except the settings of its devices, which are saved with the world.

## Tanks on an overloaded server

If the signals of a dimension need more work than a tick allows, programs run only in every second tick or less often. Pumps go on with
their last signal in every tick, so a program reacts too late. This was calculated with the program language of the mod and a simulated
tank, from which something else takes 40% of what the pump can move. The numbers are seconds until the level stays within 1% of its
target.

| Program | Full speed | 1/2 | 1/4 | 1/10 | 1/20 |
|---|---|---|---|---|---|
| `gain 4` | 19 | 18 | 15 | 34 | 249 |
| `gain 4 integral 20 s` | 41 | 91 | 184 | 464 | 951 |
| `gain 4 integral 10 s` | 21 | 44 | 94 | 234 | 482 |
| `gain 4 integral 20 s derivative 1 s` | 31 | 72 | 153 | swings | swings |
| `filter` over 1 s, then `gain 4 integral 20 s` | 45 | 95 | 191 | 1,191 | swings |

Down to a quarter of the speed, every program still holds its level and only needs longer to reach it, because its seconds become longer
too. At a tenth, those with `filter` or `derivative` start to swing. The supported size of 1,000 devices and 10,000 cables runs
at full speed.
