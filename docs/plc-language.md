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
- A new program waits half a second before its first run, so that the first signals can arrive.
- Everything starts from the beginning when you save the program and when its chunk is loaded again.

## Signals

Each input and output uses one of the 16 channels, named by its color:

`white` `orange` `magenta` `light_blue` `yellow` `lime` `pink` `gray` `light_gray` `cyan` `purple`
`blue` `brown` `green` `red` `black`

- A signal is a number from 0 to 65535. Without a signal, an input is 0.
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

- Everything except assignments and `if` stands outside of `if`.
- A timer can count `ticks`, `s` (20 ticks) or `min`. It turns off as soon as its condition does.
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

Parentheses work as usual. `and` and `or` do not look at the right side if the left side decides, so
`a != 0 and 100 / a > 5` is safe.

Signals fit both kinds:

- An input used as a condition is on from 32768, the middle of the range. This is the same rule as for
  all other blocks.
- `pump = on` sends 65535, and `pump = off` sends 0.

## When a program stops

A division by zero, or a result too large to calculate with, stops the program. The lamp turns red, all
outputs become 0, and the editor shows the place. Save the program again to restart it.

An input is 0 while the block that sends it is missing or not loaded. Check for that before you divide
by it.

## Limits

| | |
|---|---|
| Length | 8192 characters |
| Names | 64 |
| Nesting of `if`, parentheses, `not` and signs | 32 levels |
| Duration of a timer | 1 tick to 1,000,000,000 ticks |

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
