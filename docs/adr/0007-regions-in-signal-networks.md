# 7. Regions keep changes to large networks local

Status: accepted, 2026-12-30. Replaces the section on topology changes in
[ADR 4](0004-signal-engine.md).

## Context

The engine of M002 rebuilt the whole network after every change. A stress test asked what that means
for a factory with 10,000 connected cables, 500 devices and feedback loops, spread over many chunks,
when a player breaks the cable in its center. The engine needed 47,787 units of work, which is 5 game
ticks at the limit of 10,000 units per tick. All signals of the dimension stand still during that
time. Every other change to the factory cost the same, even one that splits nothing.

## Decision

### Three levels instead of two

- A **region** is a cube of 16 blocks, the same as a chunk section. The engine only sees a number.
- A **fragment** is a set of nodes in one region that are connected without leaving the region. It
  keeps its nodes, its connections to other regions (exits), and its ports grouped by channel.
- A **network** is a set of connected fragments. It keeps one value per channel.

### Algorithm

1. **Edit.** Adding, removing, connecting or disconnecting updates the neighbour lists and marks at
   most the fragments and networks at both ends as stale. A connection that closes a loop inside a
   fragment, or between two regions of the same network, marks nothing.
2. **Rebuild fragments.** A breadth-first search over nodes replaces the stale fragments. It never
   leaves a region.
3. **Rebuild networks.** A second search goes over fragments and exits, not over nodes. Whether the
   network was split is simply the result: each search that starts from a fragment without a new
   network produces one component.
4. **Combine.** New fragments find their strongest output on each channel.
5. **Resolve.** Each new network finds the strongest value of its fragments on each channel, and
   delivers it only to fragments that had a different one.
6. **Evaluate.** Devices run only if one of their inputs has changed.

All edits of a tick share one pass. Every part can stop at the work limit and continue in the next
tick.

### Complexity

`n` nodes, `m` connections, `f` fragments, `x` connections between regions, `g` pairs of fragment and
used channel, `s` the size of the changed regions with their connections. A block has at most six
neighbours, so `m` is at most `3n`.

| Operation | Before | Now |
|---|---|---|
| One edit | O(1) | O(1), plus the exits of one fragment if the connection leaves the region |
| Rebuild after a change, split or not | O(n + m) | O(s + f + x + g) |
| An output changes | O(ports on its channel) | O(outputs in its fragment + fragments with that channel + inputs that get a new value) |
| Load everything | O(n + m) | O(n + m) |
| Memory | O(n + m) | O(n + m) |

`s` cannot grow with the factory, because a region has only 4,096 blocks. `f`, `x` and `g` still do,
so the cost remains linear in the size of the network, with a much smaller factor. In the factory of
the stress test, 11,000 connected nodes form 569 fragments. The worst case is a network whose cables
cross a region border at every block. There this method has no advantage over the old one.

| Work units for one split | 1,000 cables | 10,000 cables | 100,000 cables |
|---|---|---|---|
| Before | 4,729 | 47,787 | 475,445 |
| Now | 1,005 | 8,461 | 82,695 |

The times are in [the benchmark](../benchmarks/signal-engine.md).

### Signals stay deterministic

The rules of ADR 4 are unchanged, and regions have no effect on them:

- Edits take effect at the start of a step, all at once and in the order in which they were made.
- After a split, each part has the strongest value of its own outputs in that same step. No part
  keeps a value from the time before the split.
- A device reads the current step and writes for the next one. Feedback loops therefore advance by
  one device per step, and neither the order of devices nor the order of placing blocks matters.
- If a step needs several ticks, devices never see half of it. The simulation gets slower, but the
  sequence of values stays the same.

What is deterministic is the value in each *step*. Which game tick a step falls on depends on the
load. Minecraft also decides in which tick a chunk is loaded, and that differs between runs.

### Unloaded chunks

- An unloaded chunk is treated like removed blocks. A network that crosses it is split, and each side
  goes on with its own sources. Nothing is loaded in order to find out what lies behind the border.
- Unloading and loading are edits like all others. A chunk replaces only its own fragments. The
  neighbouring ones only lose or gain an exit, because no region is larger than a chunk.
- No network is saved. After loading, networks are found again from the blocks, in any chunk order.
- A redstone output keeps its saved level for up to 20 of its block ticks until signals arrive
  ([ADR 5](0005-signal-blocks.md)).
- Feedback loops lose their state: devices write 0 until they run again. Since M008 the
  controllers in them save their outputs, see [ADR 13](0013-saved-programs.md).

## Alternatives

- **Dynamic connectivity structures** (Holm, de Lichtenberg and Thorup) handle a split in amortized
  O(log² n). They need much more code and memory. Here the search over fragments is already a small
  part of the work, and the channel values would have to be combined as well.
- **Searching from both ends of the cut** and stopping at the smaller part is fast when little is cut
  off. In the center of a factory all parts are large, and cutting a loop searches everything.
- **Another thread** would need a copy of the graph, and results would arrive at a random tick.
- **Larger regions** are faster in this factory. In a trial run of a draft, with one JVM per size,
  regions of 32 blocks took 11% less time for a split than 16 with 10,000 cables, and 29% less with
  100,000. 16 was kept because a region then never spans two chunks, and because of dense buildings: a
  region filled with cables costs up to about 28,000 units per change, and one of 32 blocks would
  cost eight times as much.

## Consequences

- Any change to the factory of the stress test fits into one tick.
- Loading a whole factory at once is slightly slower than before, because there is more to build.
- A network of 100,000 cables still needs 9 ticks for a split. Reducing that would take a third
  level, which is not worth it until someone builds such a network.
- A change in a region that is filled with cables can take up to 3 ticks. This is calculated and has
  not been measured.
- `maxWork` can be exceeded by what a network has in one region, such as all inputs of one channel.
