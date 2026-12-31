package ee.vance.antimatter.early;

import java.io.IOException;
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
}
