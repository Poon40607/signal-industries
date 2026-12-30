# 12. Lost signals and safe machines

Status: accepted, 2026-12-30. The project owner chose a setting per device for machines without a signal, programs
that pause when an input is missing unless they check for it, and no wear or random breakdowns.

## Context

Until now, a missing signal was the same as the value 0. If the cable of a tank was cut, its program saw an
empty tank and ran the pump at full power, and nobody was told. The brief asks for disconnected devices,
sensor failures, communication timeouts and a safe shutdown.

## Decision

### No signal is not 0

A channel to which no device sends has no value. It ranks below 0, so a device that sends 0 wins against none.
Devices can ask whether there is a signal (`Ports.hasSignal`) and can stop sending (`Ports.stop`). Steps, feedback
loops and work limits of [ADR 4](0004-signal-engine.md) and [ADR 7](0007-regions-in-signal-networks.md) stay
as they are.

### A signal is lost after one second

`ReceivedSignal` keeps the last value for 20 steps. Only then the signal counts as lost. So replacing a cable
does not stop a plant. After loading, it waits 100 steps, because the chunk with the sender may load later. Machines
and programs share this class. It replaces the two separate delays that the controller and the redstone output had.

The time is counted in steps of the engine and not in game ticks. An overloaded engine delivers signals later, and
must not cause false alarms.

### What each device does

| Device | Without a signal |
|---|---|
| Pump, redstone output | What its setting says: switch off (default), keep the last signal, or full power |
| Controller | Pauses and sends nothing |
| Controller whose program is stopped by a fault | Sends nothing |
| Sensor that does not run | Sends nothing |

"Full power" is for machines that are safer when they run, such as a drain. "Keep last" needs the exact last
signal after a reload, so that is saved with the settings, but only for devices with this choice.

A stopped controller used to send 0. Now everything behind it goes to its own safe state, and the player sees the
alarm at each machine that is affected.

### Programs pause

A program that calculates with a wrong 0 is worse than one that stands still. While it is paused, its variables,
timers and PID controllers do not change, so it goes on smoothly after a repair. `missing level` lets a program
handle the case itself. Then this input no longer pauses it, and reads as 0.

| Alternative | Why not |
|---|---|
| Keep reading 0, and add `missing` | Every program without the check would stay unsafe, including all existing ones |
| Stop with a fault | A player would have to restart every controller by hand after a cable was cut |

`missing` is recognized only where no older program could have such a word, as in
[ADR 10](0010-pid-control.md). It is not reserved.

### Programs that wait for each other

Two controllers can each need a signal of the other one. If a paused program sends nothing, both would wait forever.
Two rules prevent that:

1. A new program sends 0 until its first run, so its partners have a signal.
2. When a lost input returns, a paused program expects its other inputs again for one second. During that time it
   sends its last outputs, and this wakes the partner. If the others do not return, it pauses again.

### Sensors in chunks that do not run

Minecraft keeps chunks in memory whose blocks do not run, and their parts stay connected. A sensor there would send
its last measurement forever. `LevelSignals` checks every 40 ticks whether each sensor has measured since the last
check, so the signal of such a sensor ends after 2 to 4 seconds. Tanks are not checked. They notice every change of
their water, so their signal is always right.

### Alarms

| Alarm | Reason |
|---|---|
| No signal | A machine or controller has lost its signal, or never had one. It also finds a pump set to the wrong color |
| Not connected | A device with a name or on the dashboard is gone, or its cable is cut |
| Switched off by an error | See below |

A terminal remembers the block and the name of each device that it would miss. "Not connected" starts only if the device
stays away for about 3 seconds, and only if the terminal knows that it is gone. The search therefore also reports
whether the plant goes on in a place that is not loaded. In that case the device is "Not loaded", its alarm stays as it was,
and no new one starts. This replaces the rule of [ADR 11](0011-scada-terminal.md) for devices that are loaded
at different times.

### Mistakes in this mod

An exception in one device used to stop the server, and again after each start. Now the engine switches off this device
alone, ends its signals, and logs its position with the exception. The terminal shows it as failed.
Placing the block again or loading its chunk starts it again.

## Consequences

- **Existing worlds:** a program with an input that nothing is connected to now pauses. Before, it ran with 0. Machines
  react to a cut cable after one second instead of at once.
- A redstone output next to nothing has a "No signal" alarm at a terminal. There is no way to switch off this alarm for one
  device.
- Several devices that send on one channel cause no alarm. The strongest signal still counts, and if one of them
  fails, the others hide it.
- A player can lose the difference between "off" and "no signal" when looking at a machine. Its message says "No signal"
  when it is clicked.
- The order of the values in `Alarm`, `Status` and `LossReaction` is part of the network protocol, and that of `Alarm`
  also of saved worlds. New values go to the end.
