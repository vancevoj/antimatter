package ee.vance.antimatter.early;

import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Switches for the parts that run before the mod exists (same keys and file as the mod's {@code Config}): a system
 * property {@code -Dantimatter.<key>}, then {@code -Dantimatter.set=key=value,...}, then
 * {@code config/antimatter.properties}, else the default. {@code -Dantimatter.safe=true} turns everything off.
 */
public final class EarlySettings {
    private static Properties file;

    private EarlySettings() {
    }

    public static boolean on(String key, boolean def) {
        if (Boolean.getBoolean("antimatter.safe") || "true".equalsIgnoreCase(System.getenv("ANTIMATTER_SAFE"))) {
            return false;
        }
        String v = get(key);
        if (v != null && (v.trim().equalsIgnoreCase("true") || v.trim().equalsIgnoreCase("false"))) {
            return Boolean.parseBoolean(v.trim());
        }
        return def;
    }

    public static String get(String key) {
        String v = System.getProperty("antimatter." + key);
        for (String kv : System.getProperty("antimatter.set", "").split(",")) {
            int eq = kv.indexOf('=');
            if (eq > 0 && kv.substring(0, eq).trim().equals(key)) {
                v = kv.substring(eq + 1).trim();
            }
        }
        if (v == null) {
            v = file().getProperty(key);
        }
        return v;
    }

    private static synchronized Properties file() {
        if (file == null) {
            file = new Properties();
            Path cfg = gameDir().resolve("config").resolve("antimatter.properties");
            if (Files.isRegularFile(cfg)) {
                try {
                    String text = new String(Files.readAllBytes(cfg), java.nio.charset.StandardCharsets.UTF_8);
                    file.load(new java.io.StringReader(text.startsWith("\uFEFF") ? text.substring(1) : text));
                } catch (IOException | IllegalArgumentException ignored) {
                    // defaults
                }
            }
        }
        return file;
    }

    /** The game directory: FML's once known, else the launcher's {@code --gameDir} argument, else the working directory. */
    public static Path gameDir() {
        try {
            return net.neoforged.fml.loading.FMLPaths.GAMEDIR.get();
        } catch (Throwable t) {
            Path named = gameDir(System.getProperty("sun.java.command", ""));
            return named != null ? named : Path.of("").toAbsolutePath();
        }
    }

    /** The folder after --gameDir in a command line put together with spaces; its name may hold spaces as well ("Application Support"). */
    static Path gameDir(String command) {
        int from = command.indexOf(" --gameDir ");
        if (from < 0) return null;
        from += " --gameDir ".length();
        int to = command.indexOf(" --", from);
        try {
            return Path.of(to < 0 ? command.substring(from) : command.substring(from, to));
        } catch (java.nio.file.InvalidPathException lost) {
            return null; // letters Windows could not pass on
        }
    }

    /** The JDK's fully privileged lookup, through sun.misc.Unsafe (no JVM flag on JDK 21; later JDKs warn). */
    @SuppressWarnings({"deprecation", "removal"})
    static MethodHandles.Lookup trusted() throws ReflectiveOperationException {
        Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) f.get(null);
        Field lf = MethodHandles.Lookup.class.getDeclaredField("IMPL_LOOKUP");
        return (MethodHandles.Lookup) u.getObject(u.staticFieldBase(lf), u.staticFieldOffset(lf));
    }
}
