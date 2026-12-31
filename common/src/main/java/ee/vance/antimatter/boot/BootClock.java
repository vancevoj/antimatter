package ee.vance.antimatter.boot;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Start-up marks, in milliseconds since the program began. */
public final class BootClock {
    private record Mark(String name, long at) {
    }

    private static final long BEGAN = System.currentTimeMillis() - ManagementFactory.getRuntimeMXBean().getStartTime();
    private static final long ZERO = System.nanoTime();
    private static final List<Mark> MARKS = new ArrayList<>();

    private BootClock() {
    }

    public static synchronized void mark(String name) {
        MARKS.add(new Mark(name, BEGAN + (System.nanoTime() - ZERO) / 1_000_000L));
    }

    public static synchronized List<String> lines() {
        List<String> out = new ArrayList<>();
        for (Mark m : MARKS) out.add(String.format(Locale.ROOT, "%.2f s  %s", m.at / 1000.0, m.name));
        return out;
    }
}
