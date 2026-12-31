package ee.vance.antimatter.plain;

import net.neoforged.api.distmarker.Dist;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The facts a mod loader would know, for the edition that runs without one. */
public final class Plain {
    public static final String MINECRAFT = "1.21.1";
    public static final Dist DIST = Dist.CLIENT;

    public record Mod(String id, String name, String version, Path path) {
    }

    private static volatile Path gameDir;

    private Plain() {
    }

    /**
     * The launcher starts the game inside its game folder and also names it with --gameDir. The installer names it as a
     * file: address, which stays plain ASCII whatever letters the player's name has.
     */
    public static Path gameDir() {
        Path p = gameDir;
        if (p == null) {
            String s = System.getProperty("antimatter.gameDir", ".");
            p = gameDir = (s.startsWith("file:") ? Path.of(java.net.URI.create(s)) : Path.of(s)).toAbsolutePath().normalize();
        }
        return p;
    }

    public static void gameDir(Path p) {
        gameDir = p.toAbsolutePath().normalize();
    }

    public static String version() {
        return System.getProperty("antimatter.version", "dev");
    }

    static Path jarOf(Class<?> c) {
        try {
            return Path.of(c.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (Exception | LinkageError e) {
            return null;
        }
    }

    public static List<Mod> mods() {
        List<Mod> out = new ArrayList<>();
        out.add(new Mod("minecraft", "Minecraft", MINECRAFT, null));
        out.add(new Mod("antimatter", "Antimatter", version(), jarOf(Plain.class)));
        try (var in = Plain.class.getResourceAsStream("/antimatter-addons/antimatter_shaders.properties")) {
            if (in != null) {
                var p = new java.util.Properties();
                p.load(in);
                out.add(new Mod(p.getProperty("id"), p.getProperty("name"), p.getProperty("version"), jarOf(Plain.class)));
            }
        } catch (java.io.IOException unreadable) {
            throw new java.io.UncheckedIOException(unreadable);
        }
        return out;
    }
}
