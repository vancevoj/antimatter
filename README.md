# Antimatter 1.21.1

A performance mod for Minecraft Java 1.21.1. Version 0.6.4. This branch holds all editions for 1.21.1: Fabric, NeoForge and the one without a mod loader. [`main`](https://github.com/vancevoj/antimatter) lists the other Minecraft versions and has the changelog. The source is ahead of that version: what is new stands under "Next version" in the [changelog](https://github.com/vancevoj/antimatter/blob/main/CHANGELOG.md).

## Build

You need a JDK, 21 or newer. Gradle comes with the source, and it fetches the JDK 21 that this version is compiled with if you do not have it.

```
./gradlew fabric
./gradlew neoforge
./gradlew standalone
./gradlew build
```

The last one builds all three. On Windows it is `gradlew` without the `./`. The first run downloads Minecraft, the build tools and the loader. The finished files are in `build`.

Each edition is put together in `build/fabric`, `build/neoforge` or `build/standalone` and built there, so change files in the folders below, not in `build`. The one for NeoForge is a Gradle project of its own, and its build runs the unit tests too.

## Where things are

| Folder | What |
|---|---|
| `common` | what all editions share |
| `fabric-and-neoforge` | only for Fabric and NeoForge |
| `fabric-and-standalone` | only for Fabric and the edition without a mod loader |
| `neoforge-and-standalone` | only for NeoForge and the edition without a mod loader |
| `fabric` | only for Fabric |
| `neoforge` | only for NeoForge |
| `standalone` | only for the edition without a mod loader |
| `buildSrc` | how an edition is built, in Java |

A file has the same path in every folder, and an edition is `common` plus the folders with its name. If you change something in `common`, it changes for everybody. If a loader needs its own version of a file, it moves out of `common` into the folders of the loaders. The build stops when an edition would get the same file twice.

## License

[PolyForm Shield 1.0.0](LICENSE.md): use, change and share it for anything except a competing product.

Required Notice: Copyright 2026 vancevoj (https://antimatter.rip)

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.
