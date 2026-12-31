package ee.vance.antimatter.install;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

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

    /** What to tell somebody whose launcher cannot start a version of its own, otherwise null. */
    String advice(String minecraft) {
        return kind != Kind.NO_WAY ? null : name + " can only start Minecraft with a mod loader it knows. Create a Fabric or NeoForge instance for Minecraft " + minecraft
                + " in it and put the Antimatter file for that mod loader into its mods folder.";
    }

    /** Where Antimatter's own files for this Minecraft version stay (its jar, add-ons, logs). */
    Path work(String minecraft) { return home(minecraft).resolve("antimatter").resolve(minecraft); }

    /** Mojang's untouched game and its description. */
    Path vanillaJar(String minecraft) { return kind == Kind.MOJANG ? version(minecraft, ".jar") : work(minecraft).resolve("minecraft.jar"); }
    Path vanillaJson(String minecraft) { return kind == Kind.MOJANG ? version(minecraft, ".json") : work(minecraft).resolve("minecraft.json"); }

    /** Both kinds of launcher keep libraries under the same names, so what is there already is not downloaded again. */
    Path libraries() { return folder.resolve("libraries"); }

    /** The folder with the player's worlds and settings. */
    Path gameDir(String minecraft) {
        if (kind == Kind.MOJANG) return folder;
        Path root = home(minecraft), dotted = root.resolve(".minecraft"), plain = root.resolve("minecraft");
        return Files.isDirectory(dotted) && !Files.isDirectory(plain) ? dotted : plain;
    }

    /** Folders in which this launcher keeps Java. */
    List<Path> javas() {
        List<Path> out = new ArrayList<Path>();
        out.add(folder.resolve(kind == Kind.MOJANG ? "runtime" : "java"));
        return out;
    }

    /** The folder "antimatter" lies in: the game folder of Mojang's launcher, or the instance. */
    Path home(String minecraft) { return kind == Kind.MOJANG ? folder : Instances.folder(this, minecraft); }

    private Path version(String minecraft, String end) { return folder.resolve("versions").resolve(minecraft).resolve(minecraft + end); }

    @Override public String toString() { return name + " (" + folder + ")" + (used ? "" : ", never used"); }
}
