# 2. Separate source sets inside one Gradle project

Status: accepted, 2026-12-30

## Context

Simulation logic (signal graph, PLC, PID) has to be testable without Minecraft, and client-only
classes must never reach a dedicated server. A convention would eventually be broken by accident,
so the compiler should enforce both rules.

## Decision

- `core` is a source set with an empty classpath. Importing Minecraft or Fabric there does not
  compile. `main` depends on `core`, never the reverse, and the JAR contains both.
- Loom's `splitEnvironmentSourceSets()` hides client-only Minecraft classes from `main`.
- `gametest` and `datagen` are separate source sets with their own mod ids, so neither ships.
- `benchmark` depends only on `core`. Its large factory is also used by `test` and `gametest`, and it
  does not ship either.

A Gradle subproject for `core` would enforce the same rule, but needs extra setup for packaging and
for Loom's development launches. It becomes worthwhile if a second loader or game version is added.

## Consequences

Data crosses the boundary as plain Java types. `main` has to translate positions, NBT and packets
into `core` types, which costs some code and keeps the engine independent of game versions.
