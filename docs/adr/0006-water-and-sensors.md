# 6. Water in tanks, pumps and sensors

Status: accepted, 2026-12-30. The project owner chose water in tanks instead of moving water blocks.

## Context

The brief asks for light, soil moisture and temperature sensors, a water pump and a fluid tank. Later
milestones control them with PLC programs and PID, so readings and flow have to be fine-grained and
predictable.

## Decision

### Water is an exact amount in tanks

A tank holds 16 buckets, counted in the droplets of Fabric's transfer API (81000 per bucket). Pumps
move water between tanks in transactions, so none is created or lost. Because the standard API is
used, buckets and the fluid containers, tanks and pipes of other mods work too.

Tanks accept only water for now. The saved data already names the fluid, so other fluids can be added
without converting worlds.

### A tank is its own level sensor

It sends its level on its channel. 0 means exactly empty and 65535 exactly full, and in between the
signal is never more than one unit off. The display and the water in the window follow the 16-step
`power` property, so no packets or custom renderer are needed.

### The pump speed is proportional to the signal

Full signal moves one bucket per second, or 4050 droplets per tick. The rate rounds up, so any signal
above 0 moves something and only 0 stops the pump. Without a signal, for example because a cable was
cut, the pump stops.

The pump has signal ports on four sides. The two sides that touch the tanks have none. Otherwise the
level signal of an adjacent tank would switch the pump on. Blocks can now declare on which sides they
have ports, and cables show it.

A running pump repeats a block tick every tick, and a stopped one does nothing. It does not need a
block entity, because it has nothing to save.

### Sensors measure every 10 ticks

They use block ticks, so they pause in chunks that do not tick and never load a chunk. The exact
reading is not saved. After loading, a sensor sends its saved display level until it has measured
again, which avoids a drop to 0.

| Sensor | 0 | 65535 |
|---|---|---|
| Light, above the sensor | 0 | 15 |
| Soil moisture, of the farmland above the sensor | dry, or no farmland | 7 |
| Temperature | -50 °C or less | 150 °C or more |

- The soil sensor is buried under the farmland. Farmland turns into dirt under a solid block, and
  this way crops can grow above it.
- Biome temperature has no unit in Minecraft. 0 °C is where rain turns to snow (0.15), and a desert
  (2.0) has 50 °C. Each hot block that touches the sensor adds 20 °C and each cold one removes 10 °C.
  The tags `signal_industries:heat_sources` and `cold_sources` decide which blocks count, and data
  packs can extend them. The numbers are a game design choice.
- Sensors do not power redstone, because the redstone output does that. Comparators can read them.

## Consequences

- The tank is the first block entity. Its data has a version number from the start. Impossible
  contents, for example from commands, are corrected when loading.
- Water in a tank is lost when the tank is broken.
- The height of a place does not change its temperature. Minecraft keeps that calculation private.
- A sensor reading of 0 cannot be told apart from a missing sensor. Since M008 it can,
  see [ADR 12](0012-lost-signals.md).
