<!-- The text for the page of the mod on Modrinth or CurseForge. Upload the pictures from docs/images there. -->

# Signal Industries

**Build a factory that you program yourself.** Measure light, soil and temperature, pump water between tanks, write small
programs, and watch everything on one screen.

- **Cables with 16 channels.** One cable carries a separate signal for each dye color, with 65,536 steps instead of
  redstone's 16.
- **Sensors** for light, soil moisture and temperature.
- **Tanks and pumps.** A pump runs as fast as its signal says.
- **A controller with its own language.** The editor in the game marks mistakes while you type. Timers, counters, filters
  and PID control are built in.
- **A SCADA terminal** with a dashboard, graphs, alarms and manual control for the whole plant.
- **Safe when something breaks.** A cut cable raises an alarm, and you choose what each machine does without a signal.
- **Drives redstone.** An output turns a signal into redstone, and comparators can read sensors and tanks.
- **For servers too.** Several players can work on one plant at the same time.
- **English and Thai.**

```
input  level = white
output pump  = blue

pid flow = level to 40000 gain 4 integral 20 s
pump = flow
```

These four statements keep a tank at 61%, even while water is taken out of it.

## You need

- Minecraft Java Edition 1.21.1
- Fabric Loader 0.20.1 or newer
- Fabric API 0.116.19 or newer for 1.21.1
- On a server: the same version of the mod on the server and for every player

All blocks can be crafted. The recipe book shows the recipes.

## Known limits

This is a beta. Make a backup of your world before you add or update it.

- It was measured with 10 simulated players, 1,000 devices and 10,000 cables. In larger plants, signals can become slower so
  that the game does not lag.
- Tanks hold only water and lose it when they are broken. They connect to other mods through Fabric's fluid storage, but that
  has not been tried with any mod.
- Whoever may build next to a terminal controls the whole plant, except inside the spawn protection. Claim mods are not asked.
- Names and alarm limits of a device are lost when it is broken.
- Alarms make no sound and send no signal.
- No block turns redstone into a signal yet.

Please report problems on [GitHub](https://github.com/Poon40607/signal-industries/issues). The source code is there too.

License: MIT
