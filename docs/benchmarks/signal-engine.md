# Benchmark: changing a large factory

## Run it

```powershell
.\gradlew.bat signalBenchmark
```

It takes about a minute. Close other programs first, and compare only results from the same machine.

## What it measures

`FactoryLayout` builds the same factory every time. It has no randomness.

- Four arms of cables meet in one central cable. Pairs of ribs in each arm are joined at their ends,
  which forms cable loops.
- There is one device for every 20 cables: 40% sources, 40% receivers and 20% logic devices. The logic
  devices form feedback loops, eight devices long, that never settle. With 1,000 cables there are too
  few of them to close a loop, so that factory is idle when nothing changes.
- With 10,000 cables there are 500 devices, 100 of them in feedback loops, in 93 chunks. In the
  engine these are 11,000 connected nodes and 569 fragments.

| Operation | What happens |
|---|---|
| no change | One step of the feedback loops |
| split into 4 | The central cable is removed |
| repair | The central cable is placed again |
| cut a cable loop | A cable is removed whose neighbours stay connected another way |
| unload a chunk, load a chunk | All blocks in the chunk east of the center, which cuts off one arm |
| load the whole factory | An empty engine receives all blocks in one tick |

Each time covers the edits and the complete step after them, including all devices that run in it.
"Ticks" is the number of game ticks over which the mod would spread that step, at the limit of
10,000 units of work per tick that it had until M008. Since M009 the limit is 20,000, so all numbers of ticks above 1 are
about twice as high as they would be now. "Max tick" is the longest single one, without the time for handing over
the edits.

Each size runs in 5 fresh JVMs, each with a warm-up before the measurement. The signals at
the far end of each arm are compared with values calculated without the engine, and a wrong one stops
the benchmark. This happens after every change except the unloaded chunk, which is checked once it is
loaded again.

## Results of 2026-12-30

Intel Core i5-8400 (6 cores, 2.8 GHz), 32 GB DDR4-2133, Windows 11 Home, power plan "Balanced",
Temurin 21.0.13.1, 1 GB heap. The engine uses one thread. Both engines ran directly after each other
with the same benchmark code.

"Before" is the engine of M002 (commit `219cf1b`) and "now" is the one with regions
([ADR 7](../adr/0007-regions-in-signal-networks.md)).

### 10,000 cables and 500 devices

| Operation | Ticks before | Ticks now | Median before | Median now | p99 before | p99 now |
|---|---|---|---|---|---|---|
| no change | 1 | 1 | 36 µs | 41 µs | 60 µs | 63 µs |
| split into 4 | 5 | 1 | 683 µs | 190 µs | 1,322 µs | 362 µs |
| repair | 5 | 1 | 709 µs | 177 µs | 1,357 µs | 337 µs |
| cut a cable loop | 5 | 1 | 691 µs | 147 µs | 1,403 µs | 268 µs |
| unload a chunk | 5 | 1 | 748 µs | 209 µs | 1,505 µs | 350 µs |
| load a chunk | 5 | 1 | 839 µs | 278 µs | 1,672 µs | 477 µs |
| load the whole factory | 9 | 10 | 8.7 ms | 9.4 ms | 12.3 ms | 14.5 ms |

### Other sizes

| Cables | Operation | Ticks before | Ticks now | Median before | Median now |
|---|---|---|---|---|---|
| 1,000 | split into 4 | 1 | 1 | 51 µs | 18 µs |
| 1,000 | load the whole factory | 1 | 1 | 0.63 ms | 0.68 ms |
| 100,000 | no change | 2 | 2 | 0.40 ms | 0.56 ms |
| 100,000 | split into 4 | 48 | 9 | 17.4 ms | 4.7 ms |
| 100,000 | repair | 48 | 9 | 16.3 ms | 4.6 ms |
| 100,000 | cut a cable loop | 47 | 7 | 15.3 ms | 3.6 ms |
| 100,000 | load the whole factory | 81 | 97 | 185 ms | 211 ms |

<details>
<summary>Complete output, before</summary>

```
OpenJDK 64-Bit Server VM, Java 21.0.13.1, Windows 11 10.0, Intel64 Family 6 Model 158 Stepping 10, GenuineIntel, 6 processors
5 JVMs per size, one after the other; at most 10000 units of work per tick

  cables  operation                 samples  ticks  median us     p99 us     max us  max tick us         KB
    1000  no change                   14334      1        0.3        0.7      100.1          7.9        0.2
    1000  split into 4                14334      1       51.0       90.3     2152.2       2151.8       25.3
    1000  no change while split       14334      1        0.8        1.4       35.9         35.8        0.2
    1000  repair                      14334      1       48.0       78.9      575.5        575.0       17.8
    1000  cut a cable loop            14334      1       45.6       73.2      650.3        649.1       16.6
    1000  unload a chunk              14334      1       73.4      121.1     1957.1       1936.7       35.8
    1000  load a chunk                14334      1      126.3      220.9     2074.0        979.7      126.9
    1000  load the whole factory       3004      1      630.1      952.1     3365.3       2148.5      829.6
   10000  no change                    1266      1       35.8       60.0      106.7        101.6        5.7
   10000  split into 4                 1266      5      683.4     1321.5     2664.1       1009.6      162.5
   10000  no change while split        1266      1       37.4       70.1      110.1        109.0        5.7
   10000  repair                       1266      5      708.6     1357.2     2124.2       1034.3      193.7
   10000  cut a cable loop             1266      5      690.9     1402.8     2890.0       1781.7      185.2
   10000  unload a chunk               1266      5      747.8     1505.4     3148.7       1574.9      189.1
   10000  load a chunk                 1266      5      839.4     1672.4     2762.6        898.2      291.1
   10000  load the whole factory        223      9     8713.7    12330.0    13720.7        778.7     8618.7
  100000  no change                      61      2      398.1     1017.4     1017.4        819.9       54.9
  100000  split into 4                   61     48    17401.3    23917.7    23917.7       7657.4     1778.5
  100000  no change while split          61      2      575.1      963.3      963.3        749.8       54.9
  100000  repair                         61     48    16306.5    25752.6    25752.6       8042.9     2152.2
  100000  cut a cable loop               61     47    15262.0    21789.9    21789.9       7390.4     2069.9
  100000  unload a chunk                 61     47    16509.2    24101.8    24101.8       7019.6     1908.4
  100000  load a chunk                   61     48    16190.6    23189.5    23189.5       7393.9     2217.3
  100000  load the whole factory         15     81   184994.7   399093.1   399093.1     154332.1    90950.8
```

</details>

<details>
<summary>Complete output, now</summary>

```
OpenJDK 64-Bit Server VM, Java 21.0.13.1, Windows 11 10.0, Intel64 Family 6 Model 158 Stepping 10, GenuineIntel, 6 processors
5 JVMs per size, one after the other; at most 10000 units of work per tick

  cables  operation                 samples  ticks  median us     p99 us     max us  max tick us         KB
    1000  no change                   26682      1        0.3        0.6       88.6         88.5        0.3
    1000  split into 4                26682      1       17.7       29.4     2426.9       2426.8        9.7
    1000  no change while split       26682      1        0.8        1.2       95.8         95.7        0.6
    1000  repair                      26682      1       16.0       27.1     2308.6       2308.0        8.0
    1000  cut a cable loop            26682      1       16.6       30.3     2064.8       2064.5        7.7
    1000  unload a chunk              26682      1       40.8       70.5     2938.0       2285.5       20.7
    1000  load a chunk                26682      1       99.0      179.9     3036.6       2579.0      129.1
    1000  load the whole factory       2792      1      679.1     1044.0     3097.9        926.6      922.2
   10000  no change                    4480      1       40.6       62.8      294.5        294.3        5.8
   10000  split into 4                 4480      1      190.4      361.6      652.6        652.0       47.8
   10000  no change while split        4480      1       41.8       66.4      382.7        382.6        5.8
   10000  repair                       4480      1      177.2      336.5      609.3        608.1       40.5
   10000  cut a cable loop             4480      1      146.8      267.6     1260.9       1259.3       33.4
   10000  unload a chunk               4480      1      209.2      350.4     1543.0       1502.3       55.1
   10000  load a chunk                 4480      1      278.3      477.1     1564.9       1058.2      145.8
   10000  load the whole factory        208     10     9389.0    14513.4    14829.6       4352.4     9535.4
  100000  no change                     215      2      557.3     1385.5     1421.3        900.4       55.0
  100000  split into 4                  215      9     4714.1     6624.9    12960.8       4985.9      393.3
  100000  no change while split         215      2      788.2     1664.5     2506.9       1392.0       55.0
  100000  repair                        215      9     4633.2     7267.4    12398.4       8486.1      369.8
  100000  cut a cable loop              215      7     3604.3     5880.2     6695.6       1988.1      289.3
  100000  unload a chunk                215      8     4098.5     6730.5    14062.2       9400.8      334.6
  100000  load a chunk                  215      8     4214.9     6757.7    10562.2       6462.3      446.4
  100000  load the whole factory         12     97   210637.8   238870.6   238870.6      38960.5   100452.3
```

</details>

### Second run

The new engine was measured again a few minutes later. All tick counts were the same.

| | 10,000 cables | 100,000 cables |
|---|---|---|
| Medians of the five changes | 3 to 5% slower | 15 to 23% slower |
| Split, median | 199 µs | 5.4 ms |
| Split, p99 | 512 µs instead of 362 µs | 8.7 ms instead of 6.6 ms |
| Longest single tick of any operation | 21.8 ms instead of 4.4 ms | 46 ms instead of 39 ms |

<details>
<summary>Complete output, second run</summary>

```
OpenJDK 64-Bit Server VM, Java 21.0.13.1, Windows 11 10.0, Intel64 Family 6 Model 158 Stepping 10, GenuineIntel, 6 processors
5 JVMs per size, one after the other; at most 10000 units of work per tick

  cables  operation                 samples  ticks  median us     p99 us     max us  max tick us         KB
    1000  no change                   25320      1        0.3        0.7      162.2         26.3        0.3
    1000  split into 4                25320      1       17.9       44.3    10342.9      10342.6        9.7
    1000  no change while split       25320      1        0.8        1.6      635.0        634.4        0.6
    1000  repair                      25320      1       16.1       39.6     1079.0       1078.3        8.0
    1000  cut a cable loop            25320      1       17.3       39.0     1636.9       1636.2        7.7
    1000  unload a chunk              25320      1       41.9      100.3    16918.0       2175.9       20.7
    1000  load a chunk                25320      1       99.8      249.4    10474.2       5659.2      129.1
    1000  load the whole factory       2665      1      694.5     1190.5     3497.6       2364.4      922.2
   10000  no change                    3989      1       40.4       84.2     1144.6       1143.8        5.8
   10000  split into 4                 3989      1      198.9      512.2    14189.6      14189.0       47.8
   10000  no change while split        3989      1       41.8       96.0      852.6        851.7        5.8
   10000  repair                       3989      1      182.0      468.3     2802.9       2800.6       40.5
   10000  cut a cable loop             3989      1      151.9      414.7     2777.9       2776.2       33.4
   10000  unload a chunk               3989      1      220.6      599.0    21876.8      21832.7       55.1
   10000  load a chunk                 3989      1      292.3      701.1     5183.6       3230.6      145.4
   10000  load the whole factory        183     10    10268.2    43876.8    47285.6       1014.6     9495.3
  100000  no change                     175      2      717.4     2038.3     2080.2       1474.0       55.0
  100000  split into 4                  175      9     5411.0     8675.6     9292.7       3770.2      393.3
  100000  no change while split         175      2     1025.3     2137.2     2413.4       1671.6       55.0
  100000  repair                        175      9     5496.1    14507.8    40615.0      34638.6      369.8
  100000  cut a cable loop              175      7     4403.1    28967.2    36098.9      29935.9      289.3
  100000  unload a chunk                175      8     5004.3    23392.9    25605.2      20629.0      334.7
  100000  load a chunk                  175      8     5175.8     7798.9    10716.6       2705.7      446.4
  100000  load the whole factory         10     97   242658.9   289213.4   289213.4      46449.4   100452.3
```

</details>

### In a Minecraft server

`LargeFactoryGameTest` builds the factory with 10,000 cables from real blocks in 93 chunks and breaks
its center. It accepts at most 3 ticks until all 200 redstone outputs are right.

| | Before | Now |
|---|---|---|
| Outputs are right after the split | 6 ticks | 2 ticks |
| Engine time for the split | 4.7 ms, spread over 5 ticks | 1.0 ms in one tick |

The times come from a temporary copy with a timer and are **one sample each**, taken shortly after the
server started and before the JIT compiler had finished. They only show the order of magnitude.

Since M005 the test contains 100 controllers in feedback loops. The outputs are now right after 3 ticks
instead of 2, for the split as well as for the repair.

## Programs

`gradlew programBenchmark` measures the programs of controllers and takes less than a minute. It checks
whether a unit of work means about the same time for a program as for the rest of the engine, because
the limit per tick protects the game only if it does.

Each program runs in 1, 100 or 1,000 controllers of one engine. Each controller has six cables, like the
block. None of the programs ever settles, so they scan in every step. "Longest" programs fill the
limit of 8,192 characters with one kind of statement. "Most names" programs have as many of a statement
as the limit of 64 names allows, and each PID calculates in every scan with all its parts. All of this ran twice in one JVM, on the machine
described above. The table shows the second round.

| Program | Work per scan | One controller | 100 controllers | 1,000 controllers | Time per unit |
|---|---|---|---|---|---|
| Typical, 15 lines | 40 | 0.4 µs | 47 µs, 1 tick | 1.0 ms, 4 ticks | 10 to 25 ns |
| Longest, sums | 853 | 21 µs | 2.2 ms, 9 ticks | 21.6 ms, 84 ticks | 25 to 26 ns |
| Longest, conditions | 512 | 8.4 µs | 0.9 ms, 5 ticks | 8.6 ms, 50 ticks | 16 to 17 ns |
| Longest, short lines | 767 | 13 µs | 1.4 ms, 8 ticks | 14.0 ms, 72 ticks | 17 to 18 ns |
| Longest, `mod` | 5,187 | 122 µs | 13.0 ms, 50 ticks | 129 ms, 500 ticks | 23 to 25 ns |
| Most names, `pid` | 134 | 1.4 µs | 0.12 ms, 2 ticks | 1.6 ms, 14 ticks | 9 to 12 ns |
| Most names, `filter` | 56 | 0.7 µs | 63 µs, 1 tick | 0.7 ms, 6 ticks | 11 to 13 ns |

The times are medians for one complete step. "Ticks" is the number of ticks over which the step is
spread.

- 100 busy controllers with typical programs run at full speed. With 1,000, each of them scans only
  every fourth tick, and all signals of the dimension slow down with them. With the limit of M009, it would be every second
  tick. That is calculated and not measured.
- A tick that is full of programs has a median of 0.11 to 0.31 ms, whatever they calculate. In both rounds
  together, a unit took 9 to 31 ns. Splitting the large factory takes about 22 ns per
  unit: 190 µs for 8,461 units.
- `mod` is charged for 50 words. Before that, the same program took more than 220 ns per unit.
- `pid` and `filter` cost no more per word than other statements, so they need no weight of their own.
- Checking and compiling the longest programs takes 0.4 to 1.0 ms. A player can ask for that twice per
  second.
- Single ticks took far longer than the median, up to 46 ms. The garbage collector log of this run has 24
  pauses of similar lengths, up to 49 ms. This benchmark stores the time of every step, millions of them, and
  the collector has to copy them. The game does not do that. The log was not compared for the
  measurements of the engine above.

<details>
<summary>Complete output</summary>

```
OpenJDK 64-Bit Server VM, Java 21.0.13.1, Windows 11, 6 processors; at most 10000 units of work per tick

program                 chars   size controllers  ticks     step us    tick p50    tick p99    max tick  ns/unit  compile us
typical                   331    125           1      1         0.4         0.4         0.9     21845.4     10.0       128.3
typical                   331    125         100      1        50.6        50.6       112.5       293.6     12.7        47.7
typical                   331    125        1000      6      1249.5       312.1      1216.1     17211.6     31.2        40.4
longest, sums            8192   6818           1      1        19.9        19.9        29.2       274.7     23.3       993.3
longest, sums            8192   6818         100      9      1978.2       233.4       354.2       565.3     23.2       696.5
longest, sums            8192   6818        1000     84     20255.4       236.4       355.4       755.1     23.7       696.8
longest, conditions      8187   4093           1      1         8.2         8.2        11.4       422.8     16.0       676.8
longest, conditions      8187   4093         100      5       821.5       163.2       257.3      1219.3     16.0       448.1
longest, conditions      8187   4093        1000     50      8505.2       166.3       285.4       608.2     16.6       442.9
longest, short lines     8189   6132           1      1        13.5        13.5        38.4       839.1     17.6       671.3
longest, short lines     8189   6132         100      8      1351.6       184.6       344.6       607.9     17.6       708.4
longest, short lines     8189   6132        1000     72     13778.1       186.8       353.9      2878.2     18.0       679.4
longest, mod             8185  41495           1      1       122.9       122.9       383.0      8760.4     23.7       461.5
longest, mod             8185  41495         100     50     12691.0       242.7       556.2     10692.0     24.5       454.8
longest, mod             8185  41495        1000    500    124912.8       238.8       359.4       499.3     24.1       447.5
most names, pid          3924   1067           1      1         1.4         1.4         1.6      9688.9     10.4       143.2
most names, pid          3924   1067         100      2       123.5        91.6       151.6       897.7      9.2       108.3
most names, pid          3924   1067        1000     14      1503.2       111.1       200.0       688.7     11.2       106.4
most names, filter       1382    447           1      1         0.7         0.7         0.8       531.7     12.5        49.2
most names, filter       1382    447         100      1        63.2        63.2       146.9     14974.6     11.3        45.8
most names, filter       1382    447        1000      6       705.8       123.8       217.6       485.0     12.6        46.3

typical                   331    125           1      1         0.4         0.4         0.8     45511.4     10.0        15.3
typical                   331    125         100      1        47.0        47.0       108.8     37464.7     11.8        13.4
typical                   331    125        1000      4      1011.1       251.4       805.6      1192.4     25.3        13.1
longest, sums            8192   6818           1      1        21.0        21.0        36.9       364.7     24.6       749.3
longest, sums            8192   6818         100      9      2203.8       256.5       456.6     17265.9     25.8       735.1
longest, sums            8192   6818        1000     84     21626.9       254.9       427.6      1374.8     25.4       742.5
longest, conditions      8187   4093           1      1         8.4         8.4        25.8     23307.9     16.4       434.7
longest, conditions      8187   4093         100      5       875.0       171.3       415.5      3987.7     17.1       434.9
longest, conditions      8187   4093        1000     50      8592.9       166.8       338.0      1046.6     16.8       443.2
longest, short lines     8189   6132           1      1        13.0        13.0        28.3       712.9     16.9       694.4
longest, short lines     8189   6132         100      8      1412.1       193.9       442.2      6930.7     18.4       692.5
longest, short lines     8189   6132        1000     72     13973.7       185.1       353.4       892.7     18.2       665.1
longest, mod             8185  41495           1      1       121.5       121.5       237.9       611.6     23.4       448.9
longest, mod             8185  41495         100     50     12957.4       245.4       602.1     18078.5     25.0       446.5
longest, mod             8185  41495        1000    500    128647.5       244.0       450.0      1793.9     24.8       459.8
most names, pid          3924   1067           1      1         1.4         1.4         1.7       808.1     10.4       106.7
most names, pid          3924   1067         100      2       124.5        92.1       144.3       660.1      9.3       123.5
most names, pid          3924   1067        1000     14      1565.1       115.2       271.5     36407.8     11.7       115.1
most names, filter       1382    447           1      1         0.7         0.7         0.8     42502.3     12.5        45.6
most names, filter       1382    447         100      1        62.8        62.8       157.5     17756.2     11.2        45.3
most names, filter       1382    447        1000      6       708.9       123.0       240.7       460.2     12.7        46.2
```

</details>

## Lost signals and saving

M008 made "no signal" different from the value 0, lets machines wait before a signal counts as lost, and saves the
values of programs. Measured on 2026-12-31 on the machine described above. Other programs were running, but the
engine of M007 (commit `a722786`) and the new one took turns, with 5 JVMs each and the same benchmark code.

| Operation, 10,000 cables | Median before | Median now |
|---|---|---|
| no change | 41.0 µs | 42.1 µs |
| split into 4 | 196 µs | 201 µs |
| repair | 181 µs | 186 µs |
| cut a cable loop | 150 µs | 153 µs |
| unload a chunk | 215 µs | 223 µs |
| load a chunk | 289 µs | 296 µs |
| load the whole factory | 10.3 ms | 10.2 ms |

The number of ticks and the memory did not change. A step became 2 to 4% slower.

An earlier comparison on a busy machine showed twice the time for loading the whole factory. A longer measurement, 4 JVMs for
each engine with more than 400 samples each, gave 9.7 to 11.1 ms before and 9.7 to 10.1 ms now, so that result was wrong.

`gradlew programBenchmark` also measures the new work, for 1,000 devices. The first and the second round:

| Work | Median | p99 |
|---|---|---|
| Machines that have just lost their signal, per step | 92 and 108 µs | 0.2 and 2.4 ms |
| Finding out which programs have changed, before the world is saved. Typical programs | 0.7 and 0.8 ms | 1.8 and 2.2 ms |
| The same, with as many PIDs as a program can have | 4.6 and 5.4 ms | 13 and 16 ms |

- Waiting lasts 20 steps after a cut cable, or up to 100 steps after loading. After that, a machine costs nothing again.
- Minecraft saves the world every 5 minutes, and only then all programs are compared. Even 1,000 of the largest ones
  take about a tenth of a tick. Writing them to disk comes on top. That was not measured.
- The programs of the table above take the same time as before, within the usual differences between two runs. The typical
  program now gets a signal of 0 on both inputs, because it would pause without one.

<details>
<summary>Complete output</summary>

```
other work                          devices  samples   median us      p99 us
machines waiting for a lost signal     1000     3555        91.7       201.2
saving, typical                        1000      631       674.6      1784.5
saving, most names, pid                1000       89      4561.4     13329.5
machines waiting for a lost signal     1000     2106       107.5      2381.5
saving, typical                        1000      386       809.5      2159.6
saving, most names, pid                1000       73      5385.7     16282.9
```

</details>

## What the results mean

- With 10,000 cables, breaking the center takes 3.6 times less time than before, and the signals no
  longer pause for 5 ticks. A game tick has 50 ms. No other target was set for this benchmark.
- Only part of the gain comes from the regions. In a trial run of a draft, with everything in one
  region, the split took 315 µs. The rest of the difference to 683 µs comes from other changes to the
  engine, such as grouping the ports by channel.
- A step without changes and loading a whole factory became slightly slower.

## Limitations

- One machine, one operating system, one JVM. Other machines will give other times. The number of
  ticks does not depend on the machine.
- One layout, flat and with rather long lines. Densely packed cables put more nodes into a region.
- The largest size has few samples: about 200 for each change and about 10 for loading the whole
  factory. Its p99 is close to the maximum.
- Medians repeat well, but rare slow ticks do not. The longest one with 10,000 cables took 21.8 ms,
  while a chunk was unloaded, and a split once took 14.2 ms. The benchmark does not separate the engine
  from garbage collection, the JIT compiler and other programs, so the cause is not known. Do not read
  the medians as a guarantee for every tick.
- The devices of the large factory do almost nothing. Programs add their own time, as shown above.
- The benchmark contains the engine only. The time Minecraft needs for blocks, lighting, chunk loading
  and sending changes to players was not measured, and neither was a server with several players.
- Feedback loops are measured in the engine only. The server test now has them as well, with 100
  controllers, and checks their signals but not their time. Its times above are from before that.
- The program benchmark uses one JVM and cables without anything else on them.
- To repeat the "before" column, take `src/core` from commit `219cf1b` and add overloads of `addCable`
  and `addDevice` that ignore the region.
