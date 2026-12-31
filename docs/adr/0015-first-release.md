# 15. Recipes, terminal updates and the first release

Status: accepted, 2026-12-31. The project owner chose the MIT licence under the name "Poonyaphat", crafting recipes before the
release, version 0.1.0 as a beta, and that this project only prepares the files. The owner publishes them.

## Context

The mod works with several players, but nobody could get its blocks in survival, it had no licence, and
[the measurements of M009](../benchmarks/multiplayer.md) had left two weak points. When someone changed one setting, everyone with an
open terminal received the whole list of devices again, and those ticks took about three times as long as others.

## Decision

### Recipes

- All machines and sensors have the same frame: iron in the corners and a material on the sides. The item in the middle shows
  what the block does, such as a piston for the pump. So a player who knows one recipe can guess the others.
- 12 cables cost 6 copper ingots and 3 redstone. Plants need hundreds of them, and copper has few other uses.
- The controller needs nether quartz and a comparator, and the terminal needs a comparator. A player can build sensors and pumps
  early, and programs after the first visit to the Nether.
- The recipe book shows a recipe once the player has the item in its middle.

The generator writes the recipes into the namespace of the mod itself. Fabric would use that of the generator, which is a mod of
its own. `RecipeGameTest` contains the table a second time, so that a mistake in the generator cannot hide.

### One changed setting sends one device

`TerminalUpdatePayload` has a new part for devices with new settings. The whole list is sent only when other devices are in it, or in
another order, or when the dashboard changes. To find the changed device, the server compares the settings of the list and
does not describe every device again.

This changes a packet, so the number in the id of `ProtocolPayload` is 2 now. It was a good moment, because no version
had been published.

### Licence and version

MIT allows everyone to use, change and pass on the mod, also in mod packs, as long as the licence stays with it. It is in the JAR
as `LICENSE_signal-industries`. The version is `0.1.0+1.21.1`, and the website should mark it as a beta.

## Consequences

- Anyone can use this code in a mod of their own, also in one that is sold.
- Players who have tried a development version have to update server and client together.
- Changed recipes do not break worlds, so they can be balanced later.
- Players report problems on [GitHub](https://github.com/Poon40607/signal-industries/issues), where the code is public. The metadata links to it.
