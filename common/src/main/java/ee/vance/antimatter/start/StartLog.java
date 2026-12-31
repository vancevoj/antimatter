package ee.vance.antimatter.start;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** What the start did and when, in milliseconds since the program began. The game's log is not there yet, so the lines wait for it. */
public final class StartLog {
    private static final long ZERO = System.nanoTime(), BEGAN;
    private static List<String> waiting = new ArrayList<>();

    static {
        long up;
        try {   // Linux: what ProcessHandle says there is up to a second off, the system's start is known to it in whole seconds only
            String s = Files.readString(Path.of("/proc/self/stat")), u = Files.readString(Path.of("/proc/uptime"));
            up = Math.round(Double.parseDouble(u.substring(0, u.indexOf(' '))) * 1000) - Long.parseLong(s.substring(s.lastIndexOf(')') + 2).split(" ")[19]) * 10;
        } catch (IOException | RuntimeException other) {
            up = System.currentTimeMillis() - ManagementFactory.getRuntimeMXBean().getStartTime();
        }
        BEGAN = up;
    }

    private StartLog() {
    }

    public static long now() {
        return BEGAN + (System.nanoTime() - ZERO) / 1_000_000L;
    }

    public static synchronized void log(String text) {
        String l = now() + " ms " + text;
        if (waiting != null && waiting.size() < 400) waiting.add(l);
    }

    /** Everything said so far. */
    public static synchronized List<String> take() {
        List<String> l = waiting == null ? List.of() : waiting;
        waiting = null;
        return l;
    }

    @SuppressWarnings("unchecked")
    static <T extends Throwable> void raise(Throwable t) throws T {
        throw (T) t;
    }
}
