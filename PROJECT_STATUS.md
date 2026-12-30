# Project status

Last updated: 2026-12-30

| Milestone | State |
|---|---|
| M001 Project foundation and working test block | done, with the limitations below |
| M002 Graph-based signal engine | done |
| M003 Physical cables and device ports | done, with the limitations below |
| M004 Sensors and water pump | done, with the limitations below |
| M005 PLC language and runtime | not started |
| M006 PID controller | not started |
| M007 SCADA interface | not started |
| M008 Fault handling and persistence | not started |
| M009 Multiplayer validation | not started |
| M010 Performance profiling and release preparation | not started |

## Stress test of the signal engine

The question was what happens in a factory with 10,000 connected cables, 500 devices, feedback loops
and networks across chunk borders when a player breaks the cable in the center. The M002 engine
rebuilt everything and stopped all signals for 5 ticks. It now rebuilds only what is near the change.
The method is in [ADR 7](docs/adr/0007-regions-in-signal-networks.md), and all measurements with their
limitations are in [the benchmark](docs/benchmarks/signal-engine.md).

| 10,000 cables, median | Before | Now |
|---|---|---|
| Split into four networks | 683 µs in 5 ticks | 190 µs in 1 tick |
| Repair | 709 µs in 5 ticks | 177 µs in 1 tick |
| Load the whole factory at once | 8.7 ms in 9 ticks | 9.4 ms in 10 ticks |

| Requirement | Where it is tested |
|---|---|
| Every signal right after the split, compared with a separate model | `LargeFactoryTest` |
| Each change fits into one tick, counted in work and not in time | `LargeFactoryTest` |
| Chunks that come and go while cables break, placed in random order | `LargeFactoryTest` |
| Same signals with one, a few and many regions, and with tiny work limits | `SignalEngineModelTest` |
| Only the touched parts of a network are replaced | `NetworkGraphTest` |
| Real blocks in 93 chunks: split, unload and load everything, repair | `LargeFactoryGameTest` |

| Check | Result |
|---|---|
| `gradlew clean build` | passes: 126 unit tests, 52 game tests |
| 24 bugs seeded on purpose in copies of the engine | all caught; one of them by hanging the tests |
| Regions switched off in the mod | caught by `LargeFactoryGameTest`: 6 ticks instead of 2 |

## M004: what was built

Light, soil moisture and temperature sensors, a fluid tank that also measures its own level, and a
water pump that a signal controls. The project owner chose water in tanks over moving water blocks.
The design and the scales are in [ADR 6](docs/adr/0006-water-and-sensors.md).

| Requirement | Where it is tested |
|---|---|
| Readings of all sensors, and that they keep measuring | `SensorGameTest`, `TemperatureTest` |
| No drop to 0 when a sensor is loaded again | `SensorGameTest` |
| Exact tank level as a signal, also after commands change the water | `WaterGameTest`, `AnalogSignalTest` |
| Pump speed follows the signal, and no water is created or lost | `WaterGameTest` |
| Buckets, wrong liquids, players without build permission | `WaterGameTest` |
| Tank contents and pumping survive saving and loading | `WaterGameTest` |

| Check | Result |
|---|---|
| `gradlew clean build` | passes: 108 unit tests, 51 game tests |
| 24 bugs seeded on purpose in copies | all caught, after the fixes below |
| `runDatagen` run again | identical output |
| Real client, driven by a temporary script | placing, buckets, flow, cable shape, all readings, English and Thai text work |
| Save, quit to title, reload | both tanks keep their exact amount, and the pump works again |

Problems found:

- Changing the water with a command such as `/data merge block` did not change the signal. Now it does.
- Two seeded bugs were not caught at first. A sensor that starts at 0 after loading was hidden by the
  delay of the redstone output, and nothing checked that a small change of the water gets saved. Both
  are covered now.
- A reload test from M003 failed once on a busy machine. The test was wrong, not the mod: it changed
  a block before the server ran block ticks in the new chunk. The reload tests now wait for that.

## M003: what was built

Signal cables, a redstone output, and channels on the signal test block. `LevelSignals` in `src/main`
keeps the engine in line with the blocks. The design is in [ADR 5](docs/adr/0005-signal-blocks.md).

| Requirement | Where it is tested |
|---|---|
| Signals through cables, breaking and repairing, pistons | `SignalNetworkGameTest` |
| 16 channels on one cable, selected with dyes | `SignalNetworkGameTest` |
| Separate ports on all six sides of a device | `SignalNetworkGameTest` |
| Chunks unloading and loading, also in the middle of a line | `SignalNetworkGameTest` |
| Worlds saved by M001 still load | `SignalNetworkGameTest` |
| Every block has its models, textures, names and translations | `AssetFilesTest` |

| Check | Result |
|---|---|
| `gradlew clean build` | passes: 64 unit tests, 29 game tests |
| 21 bugs seeded on purpose in copies | all caught, after the fixes below |
| `runDatagen` run again | identical output |
| Real client, driven by a temporary script | placing, clicking, dyeing, marker colors, lamp, `/tick freeze`, English and Thai text work |
| Save, quit to title, reload | level and channel preserved, no flicker, signals still work |

Problems found:

- The delay that keeps an output on while its source is still loading was not tested, and removing it
  broke nothing. The new test showed how it has to work. The delay now counts the block's own ticks,
  so a tick saved with the chunk can no longer skip it.
- Fabric reports a chunk as unloaded only when it leaves memory, not when it stops ticking. The first
  version of the chunk test assumed otherwise. ADR 5 describes what this means for signals.

## M002: what was built

The engine is plain Java in `src/core`, package `dev.signalindustries.core.network`. Its rules,
trade-offs and measurements are in [ADR 4](docs/adr/0004-signal-engine.md).

| Requirement | Where it is tested |
|---|---|
| Connectivity, splitting, merging | `NetworkGraphTest` |
| Cable loops and device feedback loops | `NetworkGraphTest`, `SignalEngineTest` |
| Propagation, 16 channels, analog and digital | `SignalEngineTest`, `AnalogSignalTest` |
| Bounded work per tick, edits during a step | `SignalEngineTest` |
| All of it combined, in random circuits | `SignalEngineModelTest` |

`SignalEngineModelTest` builds 60 random circuits, edits them over 80 steps, and compares every
signal with a simple model that recomputes everything from scratch. It repeats this with work limits
of 1, 13 and unlimited, and the results are the same.

| Check | Result |
|---|---|
| `gradlew clean build` | passes: 59 unit tests, 10 game tests |
| 14 bugs seeded on purpose in copies | all caught, after the fix below |

Problem found: three of the 14 seeded bugs were not caught at first. The tests did not check that a
device stays idle when its network changes but its input does not, that a failed device's writes are
dropped, or that both merged networks are marked as replaced. All three are covered now.

## M001: what was verified

| Check | Result |
|---|---|
| `gradlew clean build` on Windows 11 | passes, no compiler warnings |
| Unit tests | 19 of 19 pass |
| Game tests on a headless server | 10 of 10 pass |
| Three bugs seeded on purpose in a copy | all three caught by the game tests |
| `runDatagen` run twice | identical output |
| JAR contents | 4 classes for Java 21, 17 textures, no test or datagen code |
| Importing Minecraft in `core`, or client classes in `main` | rejected by the compiler |
| Real client, driven by a temporary script | right-click, sneak-click, dust, lamp, and English and Thai text work |
| Save, quit to title, reload | level and redstone power preserved |
| `runServer` | loads the mod, then stops at the EULA prompt as expected |

The client script was a throwaway and is not in the repository.

## Problems found during M001

- The first full build passed although every texture was missing. Nothing in the build looked at
  asset references, so `AssetFilesTest` was added. It fails when a texture is removed.
- The game test for relayed power passed even with the bug it was meant to catch, because it placed
  the redstone dust before the lever. The order was corrected and the test now fails on that bug.
- Texture generation failed at first because the working folder's path was too long for Python on
  Windows. The README has a note about this.

## Known limitations

- Nothing can calculate with signals yet. A sensor can only be connected directly to a pump or an
  output, until programs come in M005.
- Tanks hold only water, and it is lost when the tank is broken.
- The temperature does not depend on the height of the sensor.
- A running pump works every tick. That has not been measured with many pumps.
- A cable joins every signal block next to it, so parallel lines need a space between them.
- There are no crafting recipes. The blocks come from the creative menu or `/give`.
- The large factory ran in a real world only in one test without players, and without feedback loops,
  because no block calculates yet. The effect on a server with several players is unknown.
- All measurements come from one machine. With 10,000 cables, single ticks of up to 21.8 ms occurred,
  about 100 times the median. The cause is not known.
- A network of 100,000 cables needs 9 ticks after a change, and 97 ticks when it is loaded at once.
  All signals of the dimension wait during that time.
- Feedback loops start again from 0 when their chunk is loaded, until M008 saves their state.
- No client has joined a separate dedicated server yet. The game tests run in a dedicated-server
  environment, but the full test needs the Minecraft EULA to be accepted by the project owner.
- The built JAR has not been tried in a normal launcher installation, only through Gradle.
- No licence has been chosen. The metadata says "All-Rights-Reserved" until there is one.
- There is no CI.
- Every game launch logs `Class path entries reference missing files`. The entries are output folders
  of source sets without files (resources for `core` and `client`), so it is harmless.

## Before starting M005

- Decide what players write: text, ladder diagrams, or both.
- Programs need their own execution limit, because the engine only limits how many devices run per
  tick and not how long one takes (ADR 4).
- M005 brings the first screen, so also the first network packets. The server has to check them.
