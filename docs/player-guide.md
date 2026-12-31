# Player guide

[ภาษาไทย](player-guide.th.md)

Signal Industries adds sensors, pumps and tanks that talk to each other over cables, a controller that runs your own
programs, and a terminal that shows the whole plant.

![A plant with tanks, pumps, a controller and a terminal](images/plant.png)

## Recipes

Every block is made at a crafting table. The recipe book shows a recipe as soon as you have the item in its middle.

**Signal cable:** copper ingots in the top and bottom row, redstone dust in the middle row. This makes 12 cables.

| Copper | Copper | Copper |
|---|---|---|
| Redstone | Redstone | Redstone |
| Copper | Copper | Copper |

**Machines and sensors:** iron ingots in the four corners, the side item on the four sides, and the middle item in the
middle.

| Iron | Side | Iron |
|---|---|---|
| Side | **Middle** | Side |
| Iron | Side | Iron |

| Block | Side | Middle |
|---|---|---|
| Signal test block | Copper ingot | Lever |
| Redstone output | Copper ingot | Redstone torch |
| Light sensor | Copper ingot | Daylight detector |
| Soil moisture sensor | Copper ingot | Clay ball |
| Temperature sensor | Copper ingot | Glass bottle |
| Water pump | Copper ingot | Piston |
| Fluid tank | Glass | Bucket |
| Programmable controller | Nether quartz | Redstone comparator |

**SCADA terminal:**

| Iron | Glass pane | Iron |
|---|---|---|
| Copper | **Comparator** | Copper |
| Iron | Redstone | Iron |

Mine the machines with a pickaxe to get them back. Cables need no tool.

## Signals in one minute

- A signal is a number from 0 to 65535. Redstone 15 is 65535, redstone 0 is 0.
- A cable carries 16 signals at once, one for each dye color. A new block uses white. Right-click it with a dye to change
  its color.
- A sensor and a machine understand each other if they use the same color. If several blocks send on one color, the strongest
  signal wins.
- Right-click any block with an empty hand to see its value.
- Right-clicking uses a block. To place a block against it, sneak while you click.
- Cables join every signal block next to them. Leave a gap between lines that should stay separate.

## Your first plant

You need 2 fluid tanks, 1 water pump, 1 programmable controller, a few cables, a water bucket and a blue dye.

1. Place the first tank. Stand beside it so that you look along the row, and place the pump next to it. The arrows on the pump
   show where the water goes. If they point down, you looked too steeply at the ground. Place the second tank behind the pump.
2. Right-click the pump with the blue dye. The second tank stays white.
3. Lead cables from the second tank and from the pump to the controller. They must not touch the first tank, because it sends
   on white too.
4. Right-click the controller, click into the text field, type this program, and choose "Save and Run":

   ```
   input  level = white
   output pump  = blue

   if level < 20000 then
     pump = on
   elseif level > 40000 then
     pump = off
   end
   ```

5. Fill the first tank with at least 10 water buckets. The pump fills the second tank up to about 60% and starts again below 30%.

![The program editor](images/en_program.png)

The editor marks the first mistake while you type. The [language guide](plc-language.md) explains timers, counters, and `pid`,
which holds a tank at one exact level.

## Watch the plant

Place a SCADA terminal next to any cable of the plant and right-click it. It finds all devices by itself.

![The dashboard of the terminal](images/en_dashboard.png)

- **Devices** lists everything. Give a device a name, set alarm limits, or put it on the dashboard.
- **Dashboard** shows up to 6 devices with graphs of the last two minutes.
- **Alarms** lists what went wrong and for how long. The front of the terminal turns red while there is an alarm.
- **Manual signal** takes control of one device. "Automatic" gives it back.

![A device in the terminal](images/en_devices.png)

The [terminal guide](scada-terminal.md) explains the rest.

## If something does not work

| You see | Reason |
|---|---|
| "No signal" on a pump or output | The cable is cut, or nothing sends on its color. Check both colors |
| The lamp of the controller is yellow | An input of the program has no signal. The editor names the color |
| The lamp of the controller is red | The program has stopped. Open the editor to see the place, then save again |
| The pump runs, but no water moves | The first tank is empty, the second one is full, or the pump points the other way |
| Two lines disturb each other | Their cables touch. Leave a gap, or use other colors |
| "This device is in a protected area" | It is in the spawn protection of the server. Only operators can change it |

## Good to know

- A broken tank loses its water, and a broken device loses its name and limits. A broken controller keeps its program.
- A plant works only while its chunks are loaded, like everything else in Minecraft. It continues where it was.
- Everyone who may build next to a terminal can control the plant.
- A server and all its players need the same version of the mod.
