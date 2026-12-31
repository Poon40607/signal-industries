# The SCADA terminal

A terminal shows every device of a plant in one place, raises alarms, and can take control of a single
device. Place it, connect a cable to any side, and right-click it.

It finds all devices that are connected by cable, also those behind controllers and other devices. A new
device appears within about three seconds. A terminal lists the nearest 1,000 devices and says so if
there are more.

Everyone who may build can use a terminal. In adventure mode it does not open. Devices in the spawn protection of a server
can be seen by everyone, but only operators can change them.

## Devices

Select a device in the list on the left. The square shows the color of its channel.

| Color of the text | Meaning |
|---|---|
| White | Normal |
| Red | The device has an alarm |
| Orange | The device has a manual signal |
| Gray | The device is not connected or not loaded |

The right side shows the signal and what it stands for, such as `46135 = Water: 11264 / 16000 mB`. All
numbers use the same scale from 0 to 65535 as [programs](plc-language.md). While you type a limit or a
manual signal, the line at the bottom shows what that number stands for.

| Setting | What it does |
|---|---|
| Name | Up to 32 characters, shown in all lists |
| Alarm below, Alarm above | An alarm starts when the signal leaves this range. An empty box means no limit |
| Without signal | Only for pumps and redstone outputs, see [below](#machines-without-a-signal) |
| On dashboard | Shows the device on the dashboard of this terminal |

Choose "Save" or press Enter in one of the boxes. Names, limits and manual signals belong to the device,
so all terminals of the plant show the same ones. They are lost when the device is broken or moved by a piston.

Several players can work on the same device. "Save" changes only what you have changed yourself. If two players change the
same setting, the last one counts.

## Machines without a signal

If the cable of a machine is cut, or the controller in front of it pauses or stops, the machine keeps its last signal for
one second. Then it does what you have chosen under "Without signal":

| Choice | The machine | Example |
|---|---|---|
| Switch off | stops. Every new machine does this | A pump that fills a tank |
| Keep last | goes on with the last signal, also after a restart of the server | A lamp |
| Full power | runs as fast as it can | A pump that keeps a cellar dry |

When the signal returns, the machine follows it at once. A signal of 0 is a signal, so a machine
that a program has switched off stays off with every choice.

## Take control of a device

Enter a number under "Manual signal" and choose "Set". The device now uses this number instead of its
signal, until someone chooses "Automatic".

| Device | With a manual signal |
|---|---|
| Water pump, redstone output | Uses the manual signal and ignores the cable |
| Sensor, fluid tank, signal test block | Sends the manual signal. Its own display and its comparator output keep showing the real value |
| Programmable controller | Cannot have one. Set the devices that it controls |

- Programs keep running, but they have no effect on this device.
- The manual signal stays when the terminal is broken, when nobody is near, and after a restart of the server.
- Right-click the device with an empty hand to see whether it has one.
- The integral of a `pid` keeps growing while its pump does not obey. After you choose "Automatic", the
  level swings for a while until the program has corrected this.

## Dashboard

The dashboard has room for 6 devices, each with its value, its limits as red lines, and a graph of the
last two minutes. Every terminal has its own dashboard. Click a device to open its settings.

A device that is broken or not loaded stays on the dashboard, with a gap in its graph. The graphs start
again when the terminal is loaded.

## Alarms

The terminal checks all devices twice per second, also when nobody looks at it. Its screen turns red while
there is an alarm, and the page "Alarms" lists the last 100 of them.

| Alarm | When |
|---|---|
| Too low, Too high | The signal is outside its limits |
| Program stopped | A controller has a program with a mistake or a fault |
| No signal | A machine or a program has no signal, for example because a cable is cut or because it is set to the wrong color |
| Not connected | A device that has a name or is on the dashboard is gone, or its cable is cut |
| Switched off by an error | A mistake in this mod. The log of the server says more. Place the device again to restart it |

Only the first line needs limits. The others start by themselves, "Not connected" after a few seconds.

An alarm ends when the signal is back inside by about 1% of the scale. Otherwise a tank that is filled
exactly to its limit would cause a new alarm every few seconds. New limits count immediately.

While a part of the plant is not loaded, its devices are "Not loaded". Their alarms stay as they are, and no new ones
start.

If you have removed a device on purpose, select it on the page "Devices" and choose "Remove". It is at the end of the
list. The terminal does not miss devices without a name that are not on the dashboard.

Example: a tank should warn before it is empty. Select it, enter `6000` under "Alarm below", and save. The line
at the bottom says that this is 1465 mB.
