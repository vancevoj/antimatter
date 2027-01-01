package ee.vance.antimatter.install;

import java.nio.file.Path;

/** One launcher on this computer: where it keeps what the installer reads and writes. */
final class Place {
    enum Kind { MOJANG, INSTANCES, NO_WAY }

    final Kind kind;
    /** What the player calls it. */
    final String name;
    /** The launcher's own folder. For Mojang's launcher this is the game folder as well. */
    final Path folder;
    /** The launcher was opened from here before. */
    final boolean used;
    /** When, as well as its files tell; 0 when never. */
    final long lastUsed;
    /** Kind INSTANCES: the folder with one folder per game, and the one with the pictures. */
    final Path instances, icons;

    Place(Kind kind, String name, Path folder, long lastUsed, Path instances, Path icons) {
        this.kind = kind;
        this.name = name;
        this.folder = folder;
        this.used = lastUsed > 0;
        this.lastUsed = lastUsed;
        this.instances = instances;
        this.icons = icons;
    }

    String advice(String minecraft) {
        if (kind == Kind.NO_WAY) return "Use Antimatter for Forge in a Forge instance of Minecraft " + minecraft + ".";
        return kind == Kind.INSTANCES ? "Antimatter gets a separate instance in " + name + "."
                : "Close the Minecraft Launcher first, so it sees the new version afterwards.";
    }
}
