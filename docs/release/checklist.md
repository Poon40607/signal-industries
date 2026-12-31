# Release checklist

The files are prepared. These steps need the project owner, because they need a Minecraft account, an account at a mod
website, or a decision.

## 1. Try the JAR in the normal launcher

So far, the JAR was started by Gradle and once by hand with plain Java. This checks what players really do. It takes about 20 minutes.

1. Install [Fabric Loader](https://fabricmc.net/use/installer/) 0.20.1 or newer for Minecraft 1.21.1.
2. Put these two files into the `mods` folder of a **new** game directory, not that of a world you care about:
   - `build/libs/signal-industries-0.1.0+1.21.1.jar`, not the one that ends with `-sources`
   - Fabric API for 1.21.1, version 0.116.19 or newer
3. Start the game and check:

- [ ] The title screen appears without an error window.
- [ ] A new world in **survival** opens.
- [ ] After you pick up redstone dust, the recipe book shows the signal cable. Cheats help to get the items:
      `/give @s redstone 3`, `/give @s copper_ingot 6`.
- [ ] You can craft the cable, a pump and a tank, place them, and get them back with a pickaxe.
- [ ] The [first plant](../player-guide.md#your-first-plant) works.
- [ ] After you leave the world and open it again, the program still runs.
- [ ] The language "ไทย (ประเทศไทย)" shows Thai names and screens.

## 2. Decide

- [ ] Is the name "Signal Industries" still free on the website?
- [x] Where can players report problems? On [GitHub](https://github.com/Poon40607/signal-industries/issues). The metadata of the mod links to it.

## 3. Publish

- [ ] Create the project on [Modrinth](https://modrinth.com) or CurseForge. Read their rules first.
- [ ] Icon: `src/main/resources/assets/signal_industries/icon.png`
- [ ] Description: [English](description.md), [Thai](description.th.md)
- [ ] Pictures: `docs/images`
- [ ] License: MIT
- [ ] Links: source code `https://github.com/Poon40607/signal-industries`, issues `https://github.com/Poon40607/signal-industries/issues`
- [ ] Runs on: client and server, both required
- [ ] Upload the JAR as version `0.1.0+1.21.1`, channel **Beta**, for Minecraft 1.21.1 and Fabric, with Fabric API as a required
      dependency.
- [ ] Changelog: the text from [CHANGELOG.md](../../CHANGELOG.md)
- [ ] Tag the commit from which the JAR was built, for example `v0.1.0`.
