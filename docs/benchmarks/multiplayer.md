# Measurement: ten players in a large plant

What the supported size costs the server, and how much each player receives. The project owner chose this size for M009:
10 players and 1,000 devices, among them 100 controllers that always calculate, at 10,000 cables in one dimension.

## Run it

```powershell
.\gradlew.bat runGameTest
```

`ManyPlayersGameTest` is part of the normal game tests and takes about 20 seconds of them. It writes the times into the log and fails
if a player receives more than 50 kB per second, if a screen closes, or if a program misses more than one tick.

## What it measures

- The plant is the factory of [the engine benchmark](signal-engine.md), built from real blocks. Every device has a name and
  limits. Every controller has a new output in every tick.
- Ten players stand in the middle of it. Each of them has another terminal open.
- One player places or breaks a cable every 4 ticks. Another one cuts off a quarter of the plant every 40 ticks and
  repairs it 2 ticks later. The other eight each change a setting every 10 seconds.
- "Whole dimension" is everything that Minecraft and the mod do in this dimension in a tick. "Signals" is the signal engine
  and the searches of the terminals.

The players are simulated. They use Minecraft's code for players, but there is no network behind them, and ten real clients would not
run on the development machine.

## Results of 2026-12-31

Intel Core i5-8400, Windows 11, Java 21, 1,200 ticks after a warm-up of 300. A tick has 50 ms. These are the results with the code of M010.

| | Average | Median | 99 of 100 ticks | Longest |
|---|---|---|---|---|
| Whole dimension, ten players without the plant | 0.64 ms | 0.51 ms | 2.49 ms | 14.85 ms |
| Whole dimension, ten players in the plant | 3.26 ms | 3.37 ms | 7.43 ms | 12.72 ms |
| Signals alone | 1.60 ms | 1.53 ms | 3.17 ms | 10.18 ms |

| Limit from the plan | Allowed | Measured |
|---|---|---|
| Time per tick, on average | 5 ms | 3.26 ms |
| Time per tick, 99 of 100 ticks | 10 ms | 7.43 ms |
| Data for a player with an open terminal, before compression | 50 kB per second | 12 kB per second |
| Speed of the signals | full | full, every program ran in every tick |

The largest packet has 56 kB. It is the complete list of devices with their names. Minecraft allows 1 MB.

## What the measurement has changed

### Programs were slow while someone was building

Every program ran only 870 times in 1,200 ticks. A step of the engine needs 4,660 units of work while nobody builds, and
11,800 to 13,100 when a cable was placed. The limit was 10,000 units per tick, so each of these steps took two ticks, and
all programs and timers ran at 72% of their speed. The limit is 20,000 now. The average time per tick did not change.

### All terminals worked in the same tick

A terminal reads its devices every 10 ticks. Those that were built or loaded together did it in the same tick for as long as they
existed. The place of a terminal now decides its turn.

| Ten players in the plant | Average | Median | 99 of 100 ticks | Longest |
|---|---|---|---|---|
| Terminals in the same tick | 3.25 ms | 2.06 ms | 12.85 ms | 20.34 ms |
| Terminals take turns | 3.39 ms | 3.49 ms | 7.78 ms | 13.24 ms |

### One new setting sent the whole list (M010)

When one setting changed, everyone who had a terminal of this plant open got the list of all devices again. The eight players in this
test change about 47 settings per minute, so most of the data was this list. Now they get only the changed device. A player received
up to 46 kB per second before, and up to 12 kB after that. The times per tick stayed about the same.

## Limitations

- The times are from one computer. Single long ticks vary between runs. In earlier runs with the same code, 99 of 100 ticks took
  6.35 to 8.80 ms, and the longest one 10.99 to 27.37 ms. The long ones come when a quarter of the plant is cut off or repaired, and
  some of them contain a garbage collection, but not all. `gradlew build` runs the unit tests at the same time,
  and then 99 of 100 ticks took up to 9.21 ms and the longest one 20.84 ms, in two runs. The average stayed the same.
- Sending over a network, compression and encryption happen in other threads and are not included.
- Only one plant, in one dimension. Other dimensions have their own limits, but share the same 50 ms.
