# Antimatter 1.21.1 for Fabric

A performance mod for Minecraft Java 1.21.1. Version 0.6.3. This branch holds the edition for Fabric; every Minecraft version and mod loader has a branch of its own, [`main`](https://github.com/vancevoj/antimatter) lists them and has the changelog.

## Use

Put `antimatter-fabric-1.21.1-0.6.3.jar` in the `mods` folder of a Minecraft 1.21.1 instance with Fabric Loader 0.16.10 or newer. Fabric API is not needed.

When Antimatter is the only mod (Antimatter Shaders may be next to it), it uses more CPU cores for drawing mobs and runs faster still.

## Build

JDK 21 or newer and Python 3.10 or newer, then:

```
python3 build.py
```

The first run downloads Minecraft, the build tools and the loader into `build/deps`. The jar ends up in `build/antimatter-fabric-1.21.1-0.6.3.jar`.

## Where things are

| Folder | What |
|---|---|
| `src/main` | Antimatter |
| `src/shim` | small stand-ins for loader types the code is written against |
| `rules.txt` | members of Minecraft that are opened, and what is added to its classes |
| `tools` | the build's own tools |

## License

[PolyForm Shield 1.0.0](LICENSE.md): use, change and share it for anything except a competing product.

Required Notice: Copyright 2026 vancevoj (https://antimatter.rip)

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.
