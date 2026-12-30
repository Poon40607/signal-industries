# 3. The signal test block keeps its level in the block state

Status: accepted, 2026-12-30

## Context

M001 needs one functional block. Signals range from 0 to 65535, but a block state property with
65536 values is not practical, and full resolution would need a block entity.

## Decision

- The block has 16 levels in the vanilla `power` property. Minecraft already saves and synchronizes
  block states, so M001 needs no block entity, packet or save format of its own.
- Redstone level `n` corresponds to the analog value `n * 4369`. Since 65535 = 15 * 4369, the
  mapping is exact and reaches both ends of the range.
- The block does not conduct redstone. A conducting block would pass on power from its neighbours
  and falsify the test signal.
- Players who may not build, such as those in adventure mode, cannot change the level. Vanilla
  already checks reach and spawn protection before the block is used.

## Consequences

- Devices that need full resolution will use block entities from M003 on.
- Converting analog back to redstone is not defined yet, because nothing uses it. The rounding rule,
  in particular whether a small non-zero signal may read as 0, belongs to M002.
- `signal_industries:signal_test_block` and `power` are now part of saved worlds. A game test fails
  if either is renamed.
