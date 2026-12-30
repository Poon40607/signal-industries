# 1. Minecraft 1.21.1 on Fabric, with Java 21

Status: accepted, 2026-12-30

## Context

The project brief asks for Minecraft 1.21.1 to be evaluated as the baseline, with Java 21 if it
fits. The current stable release is 26.4.1, which is the realistic alternative.

| | 1.21.1 | 26.4.1 |
|---|---|---|
| Java required by Mojang | 21 | 25 |
| Official Fabric template branch | yes, on Loom 1.20 and Gradle 9.9.4 | yes, same tools |
| Newest Fabric API | 0.116.19, published 2026-12-04 | 0.170.1 |
| Game code | obfuscated, so the build remaps it | not obfuscated |
| Server game tests | yes | yes |
| Client game tests in Fabric API | no | yes |

Checked against Mojang's version manifest, `meta.fabricmc.net`, `maven.fabricmc.net` and the
`1.21.1` and `26.4.1` branches of [fabric-example-mod](https://github.com/FabricMC/fabric-example-mod).

## Decision

Use 1.21.1. It is the version the brief names, its toolchain is still maintained, and nothing in
the planned milestones needs a newer game version.

| Component | Pinned version |
|---|---|
| Minecraft | 1.21.1, official Mojang mappings |
| Fabric Loader | 0.20.1 |
| Fabric API | 0.116.19+1.21.1 |
| Fabric Loom (`fabric-loom-remap`) | 1.20.2 |
| Gradle | 9.9.4, with distribution checksum |
| Java toolchain | 21 |
| JUnit | 6.1.3 |

The official template uses the moving version `1.20-SNAPSHOT` for Loom. This project pins the
release instead, so that builds are repeatable.

## Consequences

- Building needs two JDKs. Loom 1.20.2 requires Java 25 to run Gradle, while the mod is compiled and
  launched with the Java 21 toolchain that players of 1.21.1 have. Gradle downloads the second one.
- Rendering cannot be tested automatically. `AssetFilesTest` covers missing files; appearance needs
  a person to look.
- Moving to 26.x later means changing registration, networking, rendering and save code. `src/core`
  would not be affected. The move gets more expensive with every milestone. Before M003, the project
  owner confirmed that the project stays on 1.21.1.
