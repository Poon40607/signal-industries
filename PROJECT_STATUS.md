# Project status

Last updated: 2026-12-30

| Milestone | State |
|---|---|
| M001 Project foundation and working test block | done, with the limitations below |
| M002 Graph-based signal engine | not started |
| M003 Physical cables and device ports | not started |
| M004 Sensors and water pump | not started |
| M005 PLC language and runtime | not started |
| M006 PID controller | not started |
| M007 SCADA interface | not started |
| M008 Fault handling and persistence | not started |
| M009 Multiplayer validation | not started |
| M010 Performance profiling and release preparation | not started |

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

- The test block has 16 levels and only talks to vanilla redstone and comparators. There is no
  signal network until M002 and M003.
- There is no crafting recipe. The block comes from the creative menu or `/give`.
- No client has joined a separate dedicated server yet. The game tests run in a dedicated-server
  environment, but the full test needs the Minecraft EULA to be accepted by the project owner.
- The built JAR has not been tried in a normal launcher installation, only through Gradle.
- No licence has been chosen. The metadata says "All-Rights-Reserved" until there is one.
- There is no CI.
- Every game launch logs `Class path entries reference missing files`. The entries are output folders
  of source sets that are still empty (`client`, and resources for `core`), so it is harmless.

## Before starting M002

- Confirm Minecraft 1.21.1 as the target. Changing it later gets more expensive; see
  [ADR 1](docs/adr/0001-platform-baseline.md).
- M002 has to define feedback-loop semantics and analog-to-redstone rounding before any code
  depends on them.
