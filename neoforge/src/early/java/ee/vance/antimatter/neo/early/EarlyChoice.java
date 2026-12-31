package ee.vance.antimatter.neo.early;

import com.electronwill.nightconfig.core.Config;
import net.neoforged.fml.loading.FMLConfig;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforgespi.earlywindow.GraphicsBootstrapper;

import java.io.Reader;
import java.lang.reflect.Field;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * NeoForge asks here before it picks its early window. When the player left that choice as it comes, ours is taken for this
 * start: in memory only, config/fml.toml keeps what it says, and without Antimatter NeoForge's own window is back.
 */
public final class EarlyChoice implements GraphicsBootstrapper {
    static final String OWN = "fmlearlywindow", OURS = "antimatter";
    private static final Pattern ID = Pattern.compile("(?m)^\\s*modId\\s*=\\s*\"([^\"]+)\"");
    /** The same as early/Instant.NEOFORGE. */
    static final boolean DEFAULT_ON = on(System.getProperty("os.name", ""));
    private static Object control;

    static boolean on(String system) {
        return system.startsWith("Linux") || system.startsWith("Windows");
    }

    /** Whether mods besides Antimatter and its add-ons lie in the mods folder. */
    static boolean others;

    @Override
    public String name() {
        return OURS;
    }

    @Override
    public void bootstrap(String[] arguments) {
        try {
            if (!wanted()) {
                Files.deleteIfExists(FMLPaths.CONFIGDIR.get().resolve("antimatter-start.properties"));   // switched off: it comes back without a memory of failures
                return;
            }
            if (!OWN.equals(FMLConfig.getConfigValue(FMLConfig.ConfigValue.EARLY_WINDOW_PROVIDER))) return;
            others = others(FMLPaths.MODSDIR.get());
            if (others && ownThread(FMLPaths.MODSDIR.get())) return;
            control = FMLConfig.getBoolConfigValue(FMLConfig.ConfigValue.EARLY_WINDOW_CONTROL);
            if (others && !(Boolean) control) return;   // the player wants no window while mods load
            Config c = data();
            c.set("earlyWindowControl", true);
            c.set("earlyWindowProvider", OURS);
        } catch (Throwable t) {
            restore();
            System.out.println("[Antimatter] NeoForge keeps its own early window: " + t);
        }
    }

    /** NeoForge has made its choice (or an error came up): its settings are as they were before anything is written to the file. */
    static void restore() {
        try {
            Config c = data();
            if (OURS.equals(c.get("earlyWindowProvider"))) c.set("earlyWindowProvider", OWN);
            if (control != null) c.set("earlyWindowControl", control);
        } catch (Throwable ignored) {
            // then NeoForge writes our name; it does not find it without us and says so once
        }
    }

    private static Config data() throws ReflectiveOperationException {
        Field one = FMLConfig.class.getDeclaredField("INSTANCE"), all = FMLConfig.class.getDeclaredField("configData");
        one.setAccessible(true);
        all.setAccessible(true);
        return (Config) all.get(one.get(null));
    }

    /** The switch in Antimatter's settings, read as the mod reads it later. */
    private static boolean wanted() {
        if (Boolean.getBoolean("antimatter.safe") || "true".equalsIgnoreCase(System.getenv("ANTIMATTER_SAFE"))) return false;
        String key = "boot.instantHome", v = System.getProperty("antimatter." + key);
        for (String kv : System.getProperty("antimatter.set", "").split(",")) if (kv.trim().startsWith(key + "=")) v = kv.trim().substring(key.length() + 1);
        Path f = FMLPaths.CONFIGDIR.get().resolve("antimatter.properties");
        if (v == null && Files.isRegularFile(f)) {
            Properties p = new Properties();
            try (Reader r = Files.newBufferedReader(f)) {
                p.load(r);
            } catch (Exception unreadable) {
                return DEFAULT_ON;
            }
            v = p.getProperty(key);
        }
        return v == null ? DEFAULT_ON : !v.trim().equalsIgnoreCase("false");
    }

    /** Ixeris draws in a thread of its own and claims the game's drawing for it; our window would have claimed it for this one. By the file's name: opening every jar here takes too long. */
    static boolean ownThread(Path mods) {
        try (DirectoryStream<Path> d = Files.newDirectoryStream(mods, "*.jar")) {
            for (Path p : d) if (p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).contains("ixeris")) return true;
        } catch (Exception unreadable) {
            // then the start is as without it
        }
        return false;
    }

    static boolean others(Path mods) {
        if (!Files.isDirectory(mods)) return false;
        try (DirectoryStream<Path> d = Files.newDirectoryStream(mods, "*.jar")) {
            for (Path p : d) {
                try (ZipFile z = new ZipFile(p.toFile())) {
                    if (z.getEntry("META-INF/jarjar/antimatter-mod.jar") != null) continue;
                    ZipEntry e = z.getEntry("META-INF/neoforge.mods.toml");
                    if (e == null) return true;
                    Matcher m = ID.matcher(new String(z.getInputStream(e).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
                    if (!m.find() || !m.group(1).startsWith("antimatter")) return true;
                }
            }
            return false;
        } catch (Exception e) {
            return true;
        }
    }
}
