# Antimatter 1.7.10

Optimizes rendering, loading and memory use on the Minecraft Java 1.7.10 client. Version 0.6.5. This branch includes the Forge and standalone editions. [Other versions and changelog](https://github.com/vancevoj/antimatter).

## Install

Use Java 8 for the game. With Forge, put the matching jar in the client mods folder. Without a loader, open the standalone jar to add a separate launcher entry. No server installation is needed.

Open Video Settings to search for options and choose a preset.

## Build

Start with JDK 21. The Gradle wrapper is included. Gradle also selects a Java 8 toolchain for the game libraries and the Forge installer format. The first build downloads any missing dependencies.

```sh
./gradlew forge
./gradlew standalone
./gradlew build
```

On Windows, use `gradlew.bat`. Each edition task builds one jar. `build` builds and checks all editions. The jars are in `build/`. Run `./gradlew check` to check the packaged files against their Java, loader and installer requirements.

## Source

Each edition combines `common` with every folder named for that edition. Gradle rejects duplicate paths within an edition. Edit the source folders directly. Gradle assembles working copies under `build/`.

| Folder | Contents |
|---|---|
| `common` | Files shared by all editions |
| `forge` | Forge only |
| `standalone` | standalone only |
| `buildSrc` | Java code for assembling, building and checking each jar |

## License

[PolyForm Shield 1.0.0](LICENSE.md) applies to this source.

Required Notice: Copyright 2026 vancevoj (https://antimatter.rip)

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.
