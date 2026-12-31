# Project status

Last updated: 2026-12-31

| Milestone | State |
|---|---|
| M001 Project foundation and working test block | done, with the limitations below |
| M002 Graph-based signal engine | done |
| M003 Physical cables and device ports | done, with the limitations below |
| M004 Sensors and water pump | done, with the limitations below |
| M005 PLC language and runtime | done, with the limitations below |
| M006 PID controller | done, with the limitations below |
| M007 SCADA interface | done, with the limitations below |
| M008 Fault handling and persistence | done, with the limitations below |
| M009 Multiplayer validation | done, with the limitations below |
| M010 Performance profiling and release preparation | done, with the limitations below. The owner still has to try the JAR and publish it |

The electric motor from the brief belongs to no milestone yet. The project owner decided to build it later,
on its own.

## M010: what was built

Everything that a first version needs: crafting recipes, a licence, guides for players in English and Thai, and measurements of the
parts that nobody had measured. The project owner chose the MIT licence, recipes before the release, version 0.1.0 as a beta, and
to publish it personally. The reasons are in [ADR 15](docs/adr/0015-first-release.md), and the steps for the owner in the
[checklist](docs/release/checklist.md).

| Requirement | Where it is tested |
|---|---|
| Every block can be crafted, is in the recipe book at the right time, and drops itself | `RecipeGameTest` |
| A new setting sends one device and not the whole list, and none is forgotten | `TerminalUpdatePayloadTest`, `TerminalGameTest` |
| 1,000 machines and sensors that work in every tick | `ManyMachinesGameTest` |
| Ten players in a large plant | `ManyPlayersGameTest` |
| The icon exists and has the right size | `AssetFilesTest` |

| Check | Result |
|---|---|
| `gradlew clean build` | passes: 544 unit tests, 113 game tests |
| `gradlew multiplayerTest` | passes: all 97 checks |
| The [first plant](docs/player-guide.md#your-first-plant) of the guide in a survival world, by a temporary script in a real client | works: crafted with the recipe book, built, programmed, stops at 61%, starts again below 30%, and the terminal finds all devices |
| Ten players in the plant | 3.26 ms per tick on average, 7.43 ms in 99 of 100 ticks, at most 12 kB per second for a player instead of 46 kB |
| 1,000 machines | 1.07 ms per tick on average |
| Drawing in a real client | at most 5.59 ms in 99 of 100 frames, on the dashboard |
| Loading and unloading a plant 100 times | no memory is lost |
| Bugs seeded in the recipes and in the updates of the terminal | all 7 and all 19 caught, after the tests below were added |
| Contents of the JAR | 409 kB, without tests or tools, with the licence, the icon and both languages |

Problems found:

- **One new setting sent the whole list to everyone who had a terminal open.** This was most of the data in M009.
- **11 of the 19 bugs seeded in the new updates were not caught at first.** For example, a new alarm limit could have stayed unknown
  to other players. The mod was right, but no test would have noticed a mistake. The new tests catch all of them.
- **A test failed on a busy computer.** `pumpingContinuesAfterReloadingTheChunk` gave up after 2,400 ticks. A test server without much to
  do runs them in about a second, and then the chunk was not loaded yet. All tests that wait for a chunk have more time now.
- **The first plant in the guide had three traps**: a pump points down if the player looks steeply at the ground, a cable that touches the
  first tank mixes up the levels of both tanks, and the editor needs a click before typing. The guide mentions them now.
- The generator wrote the recipes into the namespace of the generator and not of the mod.

## M009: what was built

The first test with a dedicated server and real clients, and fixes for what went wrong with more than one player. The
project owner accepted the Minecraft EULA for local tests, and chose two automatic clients, a supported size of 10 players and
1,000 devices, and that a player decides when someone else has changed the same program. The reasons are in
[ADR 14](docs/adr/0014-several-players.md), and the measurements in [the results](docs/benchmarks/multiplayer.md).

`gradlew multiplayerTest` starts the server and the clients with the built JAR. Alice and Bob click on real blocks and buttons.
It is not part of `build`, because it opens windows and needs the EULA. See the [README](README.md#multiplayer-test).

| Requirement | Where it is tested |
|---|---|
| Two players change one device, in every order | `TerminalGameTest`, `multiplayerTest` |
| Two players change one program: follow, load, overwrite, changed again during the choice | `ControllerGameTest`, `multiplayerTest` |
| Slow connections and slow servers refuse no honest player, and a flood is still limited | `RequestLimitTest`, `ControllerGameTest`, `multiplayerTest` |
| Clients without the mod are refused with its name, with and without Fabric API | `multiplayerTest` |
| Nobody controls a device in the spawn protection from outside, except operators | `TerminalGameTest`, `multiplayerTest` |
| Blocks broken by one player while another one has their screen open | `multiplayerTest` |
| Leaving, dying, changing the dimension and becoming a spectator with an open screen | `multiplayerTest` |
| A plant far away, with nobody online, after a normal stop, and after the server was killed | `multiplayerTest` |
| Ten players, 1,000 devices, 100 busy controllers, 10,000 cables | `ManyPlayersGameTest` |
| The largest possible packets are below the limits of Minecraft | `TerminalGameTest`, `ControllerGameTest` |

| Check | Result |
|---|---|
| `gradlew clean build` | passes: 524 unit tests, 108 game tests |
| `gradlew multiplayerTest` | passes with the final code: all 97 checks |
| The same scenarios with the code of M008 | fail at shared settings, manual mode, programs, the spawn protection and the slow server, as expected. Four more checks failed because of mistakes in the test, which are corrected |
| 30 bugs seeded in the menus and the packets, on real servers | all caught, after the fixes below |
| New buttons and texts in a real client | pictures of the choice between two programs, of a mistake during the choice and of a protected device look right in windows of 320 x 240 and 640 x 360, in English and Thai |
| Ten players in the plant | 3.39 ms per tick on average, 7.78 ms in 99 of 100 ticks, every program at full speed |

Problems found:

- **Settings got lost.** "Save" sent every field of a device, so the second of two players restored old values without
  noticing it. A request contains only the changed fields now.
- **Programs got lost or were refused.** An open editor did not show that someone else had saved. Now it follows, or lets the
  player choose.
- **Honest players were refused on a slow server**, 3 of 6 saves at about 5 ticks per second. The limit counted ticks of the
  server. It measures time now, and the screens wait for the answer.
- **The spawn protection ended at the next terminal.** Every device in it could be switched from outside.
- **Clients without the mod** were let in, or refused without the name of the mod.
- **While someone was building in a large plant, all programs ran at 72% of their speed.** One step of the engine did not fit
  into its limit of work per tick. Only the test with ten players showed it, and nothing in the game would have said so. The limit
  is twice as high now.
- **All terminals that were loaded together worked in the same tick**, which took up to 20 ms with ten of them. They take turns now.
- Several checks of the new test were wrong at first, and not the mod. For example, the plant stood so close to the spawn that
  Minecraft never unloaded it, and Bob was sent to a place in the Nether without any ground, where he fell while the test waited for
  him. In one of several runs, Bob typed a name before the terminal had found the lamp again. Going away and coming back made
  that happen every time, and with the corrected test it did not happen any more.
- The test could wait forever. If the server did not start, Fabric showed the error in a window and waited for a click. It
  opens no window now, and the test ends with the message.
- `.gitignore` left out every folder named `run`, and so the settings of the test server. It is only about the folder at the top now.
- Two of the seeded bugs were not caught at first: news about a program that arrives before the answer to the player who saved it,
  and one limit of requests for all players together. The tests check both now. A third one seemed to pass, because the
  running server had built the format of the packet before the bug was put in. On a server started with it, the test fails as
  it should.

## M008: what was built

A cut cable or a broken sensor no longer looks like the value 0. A machine without a signal does what is set for it, a
program without an input pauses, and the terminal says what is wrong. Programs continue after a restart with all their
values. The project owner chose the setting for each device, programs that pause unless they check for a missing input,
and no wear or random breakdowns. The reasons are in [ADR 12](docs/adr/0012-lost-signals.md) and
[ADR 13](docs/adr/0013-saved-programs.md).

| Requirement | Where it is tested |
|---|---|
| No signal is not 0: cutting, merging, several senders, feedback loops | `SignalEngineTest`, `SignalEngineModelTest` |
| A signal is lost after one second, and after five when loading | `ReceivedSignalTest`, `LostSignalGameTest` |
| Programs pause, go on where they were, and can check for a missing input | `ProgramDeviceTest`, `ControllerGameTest` |
| Controllers that need each other recover | `ProgramDeviceTest`, `ControllerGameTest` |
| Every program goes on after saving as if nothing had happened, in random programs | `RandomProgramTest` |
| Damaged and older saved data | `ProgramStateTest`, `SavedDeviceSettingsTest`, `ControllerGameTest`, `TerminalGameTest` |
| All three settings for pumps and redstone outputs, also after a reload | `LostSignalGameTest` |
| Sensors that do not run, sources that are not loaded | `LostSignalGameTest`, `SensorGameTest` |
| A device with a mistake is switched off alone | `LostSignalGameTest`, `SignalEngineTest` |
| Alarms for lost signals and missing devices start and end once, and walking away causes none | `TerminalGameTest` |
| Chunks are saved if a program has changed its values, and only then | `ControllerGameTest` |
| A plant with more devices than the list can show causes no false alarm | `TerminalGameTest` |
| New requests of players are checked on the server | `TerminalGameTest` |

| Check | Result |
|---|---|
| `gradlew clean build` | passes: 509 unit tests, 101 game tests |
| Bugs seeded on purpose in copies of `core` | all 59 caught, after the fixes below |
| Bugs seeded in the blocks, the menus and the packets, on real servers | all 75 caught, after the fixes below |
| The same game tests without a seeded bug, on the same servers | all 23 rounds pass |
| Real client, driven by a temporary script | 60 checks pass, after the fix below: the new setting, a cut cable, pausing, alarms, removing a device, 320 x 240 and 640 x 360 windows, English and Thai |
| Save, quit to title, reload, both with a cut cable and with a running program | values, last signals and alarms are kept |
| `runDatagen` run again | identical output |
| Cost of the engine, of waiting machines and of saving | measured, see [the benchmark](docs/benchmarks/signal-engine.md#lost-signals-and-saving) |

Problems found:

- **The game crashed when a device disappeared from the list while a player looked at it.** The rows of the list
  remembered their number, and a frame could be drawn after the shorter list had arrived but before the rows were
  replaced. M007 had this mistake as well. Only the check in the real client found it, because the game tests have no
  screen. That check now draws a frame at exactly this moment on every page. It is part of the temporary script, so no
  test in the project covers it.
- **The values of a program could get lost.** The controller took them as saved whenever Minecraft asked for its data, but
  Minecraft also asks for `/data get block`, `/clone` and structure blocks. If the program did not change anything
  afterwards, its chunk was never saved. Only reading the code again found this. The test does the same now.
- With several controllers in one chunk, each save could cause another one without a reason.
- **22 seeded bugs were not caught at first**, 6 in `core` and 16 in the blocks. Among other things, the tests did not
  check that the strongest of several cables counts when others have no signal, that a saved fault keeps a program
  stopped, that values are saved when only unloading gives a reason for it, that a machine in manual mode misses no
  signal, or that a block tick which was saved with the chunk does not switch off a machine. All are covered now. In every
  case the mod itself was right. One more seeded bug had no effect at all and was replaced by two that have one.
- **Five of these gaps were hidden at first**, because tests failed for another reason. One game test builds a plant
  of more than 1,000 devices, and creating or unloading it is too much work for one tick of the engine. For some ticks all
  other signals in the test world were late, and tests that count ticks failed. It has a batch of its own now and
  waits until its plant is unloaded. The mod did what [ADR 4](docs/adr/0004-signal-engine.md) says: overload delays signals
  and does not change them.
- `gradlew programBenchmark` did not run any more, because its typical program has inputs without a signal and now pauses.
  It gets signals now.

## M007: what was built

A SCADA terminal: a block that finds every device of a plant by cable, shows their signals and states, keeps a
history of alarms, and can replace the signal of a device by a manual one. The project owner chose a block
over an item, access to the whole plant, manual signals that last until someone switches them off, and
access for everyone who may build. The [guide](docs/scada-terminal.md) is for players, and
[ADR 11](docs/adr/0011-scada-terminal.md) has the reasons.

| Requirement | Where it is tested |
|---|---|
| Devices behind controllers and other devices, loops, a limit on the work and on the list | `PlantSearchTest`, `TerminalGameTest` |
| The list follows building, breaking and unloading, and never loads a chunk | `TerminalGameTest` |
| What each machine does, also a pump that has a signal but no water | `TerminalGameTest` |
| Limits, the margin of an alarm, the history | `AlarmTest`, `TerminalGameTest` |
| Alarms start and end while nobody has the screen open | `TerminalGameTest` |
| Manual signals work against a running program and against a sensor, and survive a reload | `TerminalGameTest` |
| Settings, dashboard and history are saved, and damaged data can be loaded | `SavedDeviceSettingsTest`, `TerminalGameTest` |
| Requests of players are checked on the server | `TerminalGameTest` |
| The client knows the same as the server, although it gets only changes | `TerminalGameTest` |

| Check | Result |
|---|---|
| `gradlew clean build` | passes: 434 unit tests, 86 game tests |
| 22 bugs seeded on purpose in copies of `core/scada` | 21 caught. The last one shows only after 34 years of play in one terminal |
| 58 bugs seeded in the blocks, the menu and the packets, on real servers | all caught, after the fixes below |
| Real client, driven by a temporary script | 45 checks pass: placing, all three pages, naming, limits, manual signals, wrong numbers, windows of 320 x 240, 427 x 240 and 640 x 360, English and Thai |
| Save, quit to title, reload | dashboard, alarms, names and manual signals are kept |
| `runDatagen` and the texture script run again | identical output |
| Cost with 500 and 1,000 devices, and size of the packets | measured, see [the results](docs/benchmarks/scada-terminal.md) |

Problems found:

- The terminal asked the level for the block of a device. That loads chunks which Minecraft only keeps in
  memory, although a terminal must never load any. Parts now know their block themselves.
- Seven seeded bugs were not caught at first. The tests did not check that the terminal searches again after each
  kind of change, that a search stops at its limit, that new settings reach a player with an open screen, that a
  graph gets no sample twice, or that settings without a device are forgotten when a chunk loads. All are covered now.
- Only the check in the real client showed that the frame around the selected device was 2 pixels off, that a
  button was too narrow in the smallest window, and that the message of a blocked pump did not fit on the
  dashboard.
- Unit tests that start Minecraft wrote log files into the project folder. They now log to the console only.

## M006: what was built

Two new statements of the language: `pid` holds a value at a target, and `filter` smooths a sensor. The
project owner chose the language over a block of its own. The [guide](docs/plc-language.md#hold-a-value-pid-and-filter)
explains them and how to find the settings, and [ADR 10](docs/adr/0010-pid-control.md) has the formulas and
reasons. The block, the screen, the packet and the saved data did not change.

| Requirement | Where it is tested |
|---|---|
| Proportional, integral and derivative part, each with exact values | `PidControlTest` |
| Sampling interval, limits, windup, reset, negative gain, filter | `PidControlTest` |
| A simulated tank: what the gain alone cannot do, disturbances, overshoot | `PidControlTest` |
| Every mistake is found, with its place; faults while running | `ProgramErrorTest`, `PidControlTest` |
| The new words can still be names, so older programs keep working | `PidControlTest` |
| Any text gives a program or an error; sleeping changes no result | `RandomProgramTest` |
| The examples in the guide work | `LanguageGuideTest` |
| A real tank keeps its level while 40% and then 80% of the pump's flow is taken | `ControllerGameTest` |

| Check | Result |
|---|---|
| `gradlew clean build` | passes: 385 unit tests, 67 game tests |
| 69 bugs seeded on purpose in copies of the language, 37 of them in the new parts | all caught, after the fix below |
| 3 bugs seeded in the language of a real server | all caught by the test with the real tank |
| Real client, driven by a temporary script | typing a program, three new mistakes, saving, holding a level, a disturbance, reloading, and English and Thai text work |
| `runDatagen` run again | identical output |
| The client script of M005 run again | all 39 checks pass |
| Time that the statements take | 9 to 13 ns per unit of work, no more than others; see [the benchmark](docs/benchmarks/signal-engine.md#programs) |

Problems found:

- If one step of the integral would have crossed the limit, the whole step was skipped, and the result
  stayed below its limit. A seeded bug that no test caught led to this. The integral now fills up exactly
  to the limit.
- No test noticed a controller that sleeps while a derivative is still acting. There is one now.
- In the real client, a tank from which nobody took water ended 1.5 to 2.2% too high, because the pump cannot
  take back what the integral did too much. The simulation shows the same, so this is not a mistake of
  the mod. The guide now says when to leave the integral out.

## M005: what was built

A programmable controller: players write a short text in the game, and it reads signals, calculates and
sends signals 20 times per second. The project owner chose text over ladder diagrams, and that programs
address devices by color only. The language is described in [the guide](docs/plc-language.md), the
reasons are in [ADR 8](docs/adr/0008-plc-language.md), and the block, the screen and the network packet
are in [ADR 9](docs/adr/0009-programmable-controller.md).

| Requirement | Where it is tested |
|---|---|
| Variables, arithmetic, comparisons, `and` `or` `not`, `if`, timers, counters | `ProgramRunTest` |
| Every mistake is found before the program runs, with its place | `ProgramErrorTest` |
| Any text either compiles or gives an error; sleeping changes no result | `RandomProgramTest` |
| Long programs share the work limit of the engine | `ProgramDeviceTest`, `SignalEngineTest` |
| The examples in the guide work | `LanguageGuideTest` |
| Tank, program and pump together; faults; saving, loading, moving the block as an item | `ControllerGameTest` |
| Requests of players are checked on the server | `ControllerGameTest` |
| 100 controllers in feedback loops in a factory with 10,000 cables | `LargeFactoryGameTest` |

| Check | Result |
|---|---|
| `gradlew clean build` | passes: 323 unit tests, 66 game tests |
| 57 bugs seeded on purpose in copies, 32 of them in the language | all caught, after the fixes below |
| `runDatagen` run again | identical output |
| Real client, driven by a temporary script | typing, mistakes, saving, a fault, a change by someone else, scrolling, the smallest screen (320 x 240), and English and Thai text work |
| Save, quit to title, reload | the programs are kept and start again, and the lamps are right |
| Time that programs take | measured, see [the benchmark](docs/benchmarks/signal-engine.md#programs) |

Problems found:

- A controller next to a sensor stopped with a division by zero each time the world was loaded, because
  it ran before the sensor's signal arrived. Programs now wait half a second before their first scan.
- A program full of `mod` took ten times longer than the engine had counted for it. `mod` now counts
  as 50 words.
- Some seeded bugs were not caught at first: a program that sleeps too early, a timer with a duration
  between two ticks, a negative first value, and refused requests that do not count towards the limit
  of requests. All are covered now.
- After a click on "Save and Run" the button kept the keyboard focus. The player's next letters were
  lost, and the first "e" closed the screen. The focus now returns to the editor, the inventory key no
  longer closes this screen, and Tab indents the line. Only the check in the real client found this.
- The reload test failed on a busy machine. The test was wrong, not the mod: it unloaded the chunk
  before the server had run any block tick there, so the lamp had never changed. The test now waits, and
  also checks that a red lamp turns green when loading starts the program again.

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

- In worlds from before M008, a program with an input that nothing is connected to now pauses. Before, it read 0.
- If several devices send on one channel, nobody notices when one of them fails, because the strongest signal counts.
- A machine that is meant to have no signal still has a "No signal" alarm at a terminal. It cannot be switched off for
  one device.
- After a crash, programs continue with the values of the last save, like everything else in the world.
- The server of `multiplayerTest` logs `No key layers in MapLike[{}]`. Minecraft writes this for every flat world without settings
  of its own, so it is harmless.
- For two seconds after a plant was loaded, a terminal shows its named devices as missing. It waits so long before its first search,
  because the rest of the plant may load later.
- Only `multiplayerTest` checks the screens, and `build` does not run it. It does not look at how they are drawn.
- PID settings have to be found by trying. There is no automatic tuning. The graph of a terminal helps, but it
  shows only two minutes.
- The integral of a PID program keeps growing while its pump is in manual mode, so the level swings after
  the return to automatic.
- Whoever may build next to one terminal controls the whole plant, except for devices in the spawn protection. Protection
  mods are not asked for each device.
- Whoever may build at a cable can send signals through it into the spawn protection.
- The server and all clients need the same version of the mod.
- Whenever a device is added to or removed from a plant, or a dashboard changes, an open terminal gets the whole list of devices
  again, up to 56 kB for 1,000 devices with names.
- A device that is broken or moved by a piston loses its name, limits and manual signal.
- Alarms cannot be confirmed, make no sound and send no signal.
- A terminal cannot show or change the values inside a program.
- Minecraft draws Thai vowels and tone marks next to their letter instead of above it, as in the rest of the game.
- When the server is overloaded, signals slow down but pumps do not. At a tenth of the speed, PID programs with a
  `derivative` or a `filter` start to swing. That is [calculated](docs/benchmarks/release.md#tanks-on-an-overloaded-server) with a
  simulated tank and was not seen in a world.
- The editor marks only the first mistake. It has no undo, no colors for words, and cannot save a draft
  with a mistake.
- If someone else changes the program while the editor is open, the player has to choose one of the two texts. The other
  one is lost.
- With 1,000 busy controllers, all signals of the dimension run at about half of the speed. That is
  calculated from the measurement with the old limit.
- Tanks hold only water, and it is lost when the tank is broken.
- The temperature does not depend on the height of the sensor.
- A cable joins every signal block next to it, so parallel lines need a space between them.
- No block turns redstone into a signal.
- The costs of the recipes are a first guess. Nobody has played a whole survival world with them.
- More than two real clients have never played together. The ten players of the load test are simulated and have no
  network. Nobody has tested it over the internet.
- All measurements come from one machine. With 10,000 cables, single ticks of up to 27.4 ms occurred, mostly when a large part of the
  plant was cut off or repaired. Garbage collection explains some of them, but not all. While other programs kept the
  computer busy, 99 of 100 ticks took up to 14.4 ms, and the longest one 93 ms.
- A network of 100,000 cables needs about 5 ticks after a change, and about 50 when it is loaded at once. These numbers are
  calculated from the measurement with the old limit. All signals of the dimension wait during that time.
- The built JAR runs in a client and a server without the development environment. It was also started once without Gradle, with plain
  Java and a normal `mods` folder, and opened a survival world. It has not been tried in the Minecraft launcher, which is not installed on
  the development machine.
- The metadata has no link where players can report problems, because there is no page yet.
- There is no CI.
- Every game launch logs `Class path entries reference missing files`. The entries are output folders
  of source sets without files (resources for `core` and `client`), so it is harmless.

## What is left for the release

These steps need the project owner. The [checklist](docs/release/checklist.md) explains them.

- Try the JAR in the normal Minecraft launcher.
- Decide where players can report problems, and add the link to the metadata.
- Create the project on Modrinth or CurseForge and upload the JAR.
