# Signal Industries

A Fabric mod for Minecraft Java Edition 1.21.1 that is being built, milestone by milestone, into a
programmable industrial automation sandbox. So far there are signal cables with 16 channels, light,
soil moisture and temperature sensors, water tanks, pumps, a redstone output, a controller that runs
programs you write in the game, and a terminal that watches and controls the whole plant.

![A plant with tanks, pumps, a controller and a terminal](docs/images/plant.png)

- **To play:** the [player guide](docs/player-guide.md) ([ภาษาไทย](docs/player-guide.th.md)) has the crafting recipes and the first
  plant, step by step.
- **To build or change it:** read on. [PROJECT_STATUS.md](PROJECT_STATUS.md) says what is done, and
  [CHANGELOG.md](CHANGELOG.md) what each version brought.

## Requirements

| | Version |
|---|---|
| Minecraft | 1.21.1 |
| Fabric Loader | 0.20.1 or newer |
| Fabric API | 0.116.19+1.21.1 or newer for 1.21.1 |
| Java, to play | 21 or newer |
| Java, to build | 25 to start Gradle, which Loom requires; Gradle downloads JDK 21 itself if it is missing |

On Windows, keep the project in a short path. Some files sit about 85 characters below the project
folder, and programs without long-path support fail beyond 260 characters in total.

## Build and test

```powershell
.\gradlew.bat build
```

This compiles the mod, runs the unit tests, starts a headless Minecraft server for the game tests,
and writes `build/libs/signal-industries-0.1.0+1.21.1.jar`. The first build downloads Minecraft and
takes several minutes.

| Command | Purpose |
|---|---|
| `.\gradlew.bat test` | Unit tests only; takes seconds |
| `.\gradlew.bat runGameTest` | In-game tests on a headless server |
| `.\gradlew.bat multiplayerTest` | A dedicated server and real clients, see [below](#multiplayer-test) |
| `.\gradlew.bat runDatagen` | Rewrites `src/main/generated` after a datagen provider changes |
| `python tools/generate_textures.py` | Redraws the block textures and the icon |
| `.\gradlew.bat signalBenchmark` | Measures the signal engine with a large factory; see [the results](docs/benchmarks/signal-engine.md) |
| `.\gradlew.bat programBenchmark` | Measures the programs of controllers; the results are in the same file |

## Launch

Client:

```powershell
.\gradlew.bat runClient
```

Dedicated server:

```powershell
.\gradlew.bat runServer
```

The first server start stops and creates `run/eula.txt`. Read the
[Minecraft EULA](https://aka.ms/MinecraftEULA), and if you agree, set `eula=true` and start it again.
The development client has no Minecraft account session, so to join with it, also set
`online-mode=false` in `run/server.properties`. Do that only on a local test server.

### Multiplayer test

`.\gradlew.bat multiplayerTest` starts a dedicated server with the built JAR and two clients, Alice and Bob, who play by
themselves: they build, change the same devices and programs, disconnect, die, and come back after the server was
stopped and killed. Two more clients try to join without the mod. The test compares both clients with the server and takes
about four minutes.

- It opens four game windows. Do not click into them.
- It needs `run/multiplayer/server/eula.txt` with `eula=true`. The test does not accept the EULA for you.
- It runs five programs side by side, so it needs a computer with at least 5 processor threads and about 8 GB of free
  memory. It is not part of `build`.
- The server accepts connections from this computer only.
- The very first run in a new folder can stop with a `TimeoutException`, because Minecraft unpacks its server while the clients
  start. Run it again then.

To play outside the development environment, put the JAR and Fabric API in the `mods` folder of a
Fabric 1.21.1 installation. A dedicated server and every client that joins it both need the same version of the mod. The server
refuses other clients and says why.

## Try it

All blocks can be crafted, see the [recipes](docs/player-guide.md#recipes), and are in the Redstone Blocks tab of the creative
inventory. For the first steps, with commands:

```
/give @s signal_industries:signal_test_block
/give @s signal_industries:signal_cable 64
/give @s signal_industries:redstone_output
```

1. Place a signal test block, a few cables in a line, a redstone output at the end, and a redstone
   lamp next to the output.
2. Right-click the test block. Its level rises by one, another LED lights, and the output and lamp
   follow. Sneak and right-click with an empty hand to step down. Both directions wrap around.
3. Right-click the output with an empty hand. A message such as
   `Signal: 34952 / 65535 (redstone 8), channel: White` shows the exact value.
4. Right-click the test block with red dye. It now sends on the red channel, so the output turns
   off. Dye the output red as well and it turns on again.
5. Add a second test block and output on another color to the same cable. The two signals do not
   affect each other. If two sources share a channel, the stronger one wins.

To place a block against a device, sneak while you right-click. Otherwise the click uses the device.

Cables join every signal block next to them. Keep one block of space between lines that should stay
separate, or give them different channels. Devices do not pass signals through themselves.

### Pump water

1. Place a fluid tank. Stand so that you look along the row you want to build, and place a water pump
   next to the tank and a second tank behind the pump. The water flows in the direction in which you
   looked when placing the pump, and the arrows on the pump show it.
2. Fill the first tank with water buckets.
3. Sneak and place a signal test block on top of the pump, then raise its level. The pump moves up to
   one bucket per second, depending on the signal.
4. Right-click the pump or a tank with an empty hand to see the flow or the amount of water.

A tank also sends its level as a signal. Lead a cable from a tank to the side of the pump, and the
pump slows down as the tank empties.

### Measure

| Block | Where to place it |
|---|---|
| Light sensor | Anywhere; it measures the light above itself |
| Soil moisture sensor | Under farmland, so that crops can grow above it |
| Temperature sensor | Anywhere; hot blocks such as lava or a burning furnace and cold ones such as ice count if they touch it |

Right-click a sensor with an empty hand to see its reading. Connect it to a redstone output to switch
vanilla redstone with it.

### Write a program

1. Place a programmable controller and connect a cable to any side of it.
2. Right-click it, type a program, and choose "Save and Run" or press Ctrl+S.

This one keeps a tank between two levels. The tank sends on white, and the pump listens to blue:

```
input  level = white
output pump  = blue

if level < 20000 then
  pump = on
elseif level > 40000 then
  pump = off
end
```

The editor marks the first mistake while you type and shows the current signals next to the program. The
lamp on the block is off without a program, green while one runs, yellow while it waits for a missing signal, and red
after a fault. A broken controller keeps its program in the item. The [language guide](docs/plc-language.md) explains everything
else, with more examples.

Two statements hold the tank at one exact level instead, even while water is taken out of it:

```
input  level = white
output pump  = blue

filter smooth = level over 1 s
pid    flow   = smooth to 40000 gain 4 integral 20 s

pump = flow
```

The guide also explains [how to find the numbers](docs/plc-language.md#find-the-settings) for other machines.

### Watch the whole plant

1. Place a SCADA terminal next to any cable, controller or device of the plant.
2. Right-click it and open the page "Devices". Every device that is connected by cable is there, also
   behind controllers.
3. Select a tank, give it a name, enter `6000` under "Alarm below", switch on "On dashboard", and save.
4. Select a pump, enter `0` under "Manual signal", and choose "Set". The pump stops, although the program
   still wants it to run. "Automatic" gives the control back to the program.

Now break the cable of the tank. After a second the controller pauses and the pump switches off, and the terminal
reports both. Place the cable again, and everything goes on where it was. What a machine does without a
signal can be set for each one.

The dashboard shows up to 6 devices with graphs of the last two minutes. The front of the terminal turns red
while there is an alarm. The [guide](docs/scada-terminal.md) explains the rest.

## Source layout

| Folder | Contents | In the JAR |
|---|---|---|
| `src/core` | Simulation logic; cannot see Minecraft or Fabric | yes |
| `src/main` | Blocks and their connection to the simulation, for client and server | yes |
| `src/client` | Client-only code, such as the program editor, the terminal's screen and block colors | yes |
| `src/test` | JUnit tests | no |
| `src/gametest` | Tests that run inside a Minecraft server | no |
| `src/datagen` | Generators for models, loot tables, tags and recipes | no |
| `src/benchmark` | A large factory for tests, and the measurements | no |

The reasons for the main technical choices are in [docs/adr](docs/adr). The steps for a release are in
[docs/release/checklist.md](docs/release/checklist.md).

## License

[MIT](LICENSE)
