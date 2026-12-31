# Programs for the programmable controller

A program reads signals, calculates, and sends signals, 20 times per second. This one keeps a tank
filled:

```plc
# White: level of the tank. Blue: the pump that fills it.
input  level = white
output pump  = blue

if level < 20000 then
  pump = on
elseif level > 40000 then
  pump = off
end
```

Right-click a controller to open the editor, and choose "Save and Run" or press Ctrl+S. Tab inserts two
spaces. The editor shows the first mistake while you type. A program with a mistake cannot be saved from the editor, and
the old one keeps running until then.

## How a program runs

1. The controller reads all inputs.
2. It runs the program once from top to bottom.
3. It sends all outputs.

Then it starts again. Variables, timers and counters keep their values in between.

- There are no loops. The program as a whole repeats anyway.
- An output keeps its value until the program assigns another one. In the example above, nothing
  happens between the two levels, so the pump neither starts nor stops there.
- A new program waits until all its inputs have a signal, and sends 0 until then. After one second without a
  signal, it [pauses](#when-a-signal-is-missing).
- Everything starts from the beginning when you save the program.
- If someone else saves the program while you have it open, you see the new version at once. If you have already typed
  something, you choose: "Load Their Version" throws your text away, and "Overwrite" throws theirs away. Copy a text
  first if you want to keep both.
- When the chunk is loaded again, the program goes on where it was, with all its values.

## Signals

Each input and output uses one of the 16 channels, named by its color:

`white` `orange` `magenta` `light_blue` `yellow` `lime` `pink` `gray` `light_gray` `cyan` `purple`
`blue` `brown` `green` `red` `black`

- A signal is a number from 0 to 65535. No signal is not the same as 0, see
  [below](#when-a-signal-is-missing).
- All six sides of the controller belong to it. If a color arrives on several sides, the strongest
  signal counts. Outputs are sent to all sides. Cables on different sides stay separate.
- Each color can be used once per program, either as an input or as an output.
- Outputs are rounded and limited to the range from 0 to 65535.

## Statements

Each statement ends at the end of its line. A `#` starts a comment. Capital and small letters mean the
same. Names may contain letters of any language, digits and `_`.

| Statement | Meaning |
|---|---|
| `input level = white` | Reads the white channel |
| `output pump = blue` | Sends on the blue channel |
| `var runs = 0` | A variable with its first value, which is a number, `on` or `off` |
| `runs = runs + 1` | Assigns a value to a variable or output |
| `if … then` `elseif … then` `else` `end` | Runs the first part whose condition is on |
| `timer full = level > 60000 for 3 s` | On once the condition has been on for 3 seconds without a break |
| `counter fills = full reset start` | Counts how often the first condition turns on; 0 while the second one is on |
| `filter smooth = level over 1 s` | Follows a number slowly, see [below](#hold-a-value-pid-and-filter) |
| `pid flow = smooth to 40000 gain 4` | Moves a number to a target, see [below](#hold-a-value-pid-and-filter) |

- Everything except assignments and `if` stands outside of `if`.
- Durations are given in `ticks`, `s` (20 ticks) or `min`.
- A timer turns off as soon as its condition does.
- Declare a name above the line that uses it.

## Values

There are numbers and switches. A switch is `on` or `off`, and so is the result of a comparison.

| Operators, the strongest first | Meaning |
|---|---|
| `-x` | The opposite number |
| `*` `/` `mod` | `mod` is the remainder of a division |
| `+` `-` | |
| `<` `<=` `>` `>=` `==` `!=` | Compare two numbers. The last two also compare two switches. |
| `not` | |
| `and` | |
| `or` | |

`missing level` is a switch too, see [below](#when-a-signal-is-missing). Only the name of an input can follow it.

Parentheses work as usual. `and` and `or` do not look at the right side if the left side decides, so
`a != 0 and 100 / a > 5` is safe.

Signals fit both kinds:

- An input used as a condition is on from 32768, the middle of the range. This is the same rule as for
  all other blocks.
- `pump = on` sends 65535, and `pump = off` sends 0.

## Hold a value: `pid` and `filter`

A pump that is only switched on and off keeps a tank between two levels. A `pid` keeps it at one level,
even while water is taken out, because it runs the pump just as fast as needed:

```plc
# White: level of the tank. Blue: the pump that fills it.
input  level = white
output pump  = blue

filter smooth = level over 1 s
pid    flow   = smooth to 40000 gain 4 integral 20 s

pump = flow
```

`filter` smooths a value that jumps. After a sudden change, about two thirds of it have arrived after the
given duration.

`pid` compares a value with its target and calculates a result from the difference. The gain is
required. These settings can follow it in any order, each of them once:

| Setting | Meaning | Without it |
|---|---|---|
| `integral 20 s` | Changes the result for as long as there is a difference. A shorter time makes it stronger. | A difference remains |
| `derivative 1 s` | Brakes while the value changes. A longer time makes it stronger. | No brake |
| `limit 0 to 30000` | The lowest and highest result | 0 to 65535 |
| `every 1 s` | How often it calculates | 10 ticks, as often as the sensors measure |
| `reset stopped` | While this condition is on, the result is the lower limit, and it starts again afterwards | Never |

- The value, the target and the gain can be calculations, so a target can come from an input. Durations
  and limits are plain numbers.
- The gain is how strongly the result reacts: with `gain 4`, a difference of 1000 gives 4000.
- Use a negative gain if a higher result lowers the value, for example for a pump that empties the tank.
- The result can only be read. To control a machine, assign it to an output.

### Find the settings

1. Start with the gain alone. Raise it until the value moves quickly, but does not swing up and down.
   While something works against it, such as a loss of water, it stops beside the target.
2. Add `integral` with a long time, such as `1 min`, and shorten it until the rest of the difference
   disappears quickly enough. If the value now goes too far or swings, make the time longer again.
3. If it still goes too far, try a short `derivative`. It reacts to every small jump, so use it together
   with a `filter`.

This is what the settings do to an empty tank with a target of 40000. At full power, the pump would need 16
seconds to fill the tank, and 40% of what it can move is lost all the time:

| Settings | Stays within 2% of the target after | Goes too far by |
|---|---|---|
| `gain 4` | never; it stays 10% below | 0% |
| `gain 4 integral 20 s` | 32 s | 0% |
| `gain 4 integral 10 s` | 20 s | 0.9% |
| `gain 2 integral 10 s` | 45 s | 7.4% |
| `gain 4 integral 20 s derivative 1 s` | 27 s | less than 0.1% |

Percentages are parts of the full range.

Leave out `integral` if nothing takes water from the tank. The gain alone then reaches the target exactly.
With `integral 20 s`, the pump would move 2.7% too much and could not take it back.

## When a signal is missing

If a cable is cut or a sensor is broken, the program keeps the last value for one second. That is enough to
replace a cable. Then it pauses:

- The lamp turns yellow, and the editor says for which color the program waits.
- The controller sends no signals. Machines do what is
  [set for this case](scada-terminal.md#machines-without-a-signal). Normally they switch off.
- Variables, timers and PID controllers stand still.

When the signal is back, the program goes on by itself.

A program can also handle this itself. `missing level` is on while the input `level` has no signal. A program that
contains it does not pause without this input, and reads it as 0. This one switches on a lamp:

```plc
input  level = white
output pump  = blue
output alarm = red

if missing level then
  pump  = off
  alarm = on
else
  pump  = level < 40000
  alarm = off
end
```

After loading the world, the controller waits up to five seconds for its signals instead of one, because other parts of the
plant may be loaded later.

## When a program stops

A division by zero, or a result too large to calculate with, stops the program. The lamp turns red, the
controller sends no signals, and the editor shows the place. Save the program again to restart it. Loading the
world does not restart it.

## Limits

| | |
|---|---|
| Length | 8192 characters |
| Names | 64 |
| Nesting of `if`, parentheses, `not` and signs | 32 levels |
| Durations | 1 tick to 1,000,000,000 ticks |

All signals of a dimension share a limited amount of work per tick. If there are too many busy
controllers, signals, timers and programs all become slower together, but the game does not lag. A
controller whose values do not change needs no work.

## Examples

A light that blinks once per second:

```plc
output lamp = red
var tick = 0

tick = (tick + 1) mod 20
lamp = tick < 10
```

A button that switches a machine on and off. The counter counts how often the button was pressed:

```plc
input  button  = white
output machine = blue

counter presses = button reset off
machine = presses mod 2 == 1
```

Stop a pump after it has moved water for a minute without the tank getting full:

```plc
input  level = white
input  reset_button = red
output pump  = blue
output alarm = orange
var    broken = off

timer too_long = pump and level < 60000 for 1 min

if too_long then
  broken = on
elseif reset_button then
  broken = off
end
pump  = level < 60000 and not broken
alarm = broken
```

Hold a tank at a level that another block sends, but only while a switch is on:

```plc
input  level  = white
input  wanted = red
input  switch = green
output pump   = blue

pid flow = level to wanted gain 4 integral 20 s reset not switch
pump = flow
```
