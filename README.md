# Signal Industries

A Fabric mod for Minecraft Java Edition 1.21.1 that is being built, milestone by milestone, into a
programmable industrial automation sandbox. So far there is one working block and a tested signal
engine that is not connected to the game yet. See [PROJECT_STATUS.md](PROJECT_STATUS.md) for what
is done.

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
| `.\gradlew.bat runDatagen` | Rewrites `src/main/generated` after a datagen provider changes |
| `python tools/generate_textures.py` | Redraws the block textures |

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

To play outside the development environment, put the JAR and Fabric API in the `mods` folder of a
Fabric 1.21.1 installation. A dedicated server and every client that joins it both need the mod.

## Try the signal test block

1. Create a creative world with cheats and run `/give @s signal_industries:signal_test_block`, or
   take the block from the Redstone Blocks tab.
2. Place it with redstone dust and a lamp next to it.
3. Right-click it. The level rises by one, another LED lights, and a message such as
   `Signal: 34952 / 65535 (redstone 8)` appears above the hotbar.
4. Sneak and right-click with an empty hand to step down. Both directions wrap around.
5. A comparator facing away from the block outputs the same level.

## Source layout

| Folder | Contents | In the JAR |
|---|---|---|
| `src/core` | Simulation logic; cannot see Minecraft or Fabric | yes |
| `src/main` | Blocks and registration, for client and server | yes |
| `src/client` | Client-only code; does not exist until something needs it | yes |
| `src/test` | JUnit tests | no |
| `src/gametest` | Tests that run inside a Minecraft server | no |
| `src/datagen` | Generators for models, loot tables and tags | no |

The reasons for the main technical choices are in [docs/adr](docs/adr).
