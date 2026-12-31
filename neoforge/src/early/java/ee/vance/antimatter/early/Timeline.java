package ee.vance.antimatter.early;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Loading progress for the bar at the bottom of the screen, weighted by how long each phase took on this machine the
 * last time. Marks are the boot probe's (seconds since JVM start); the previous launch's marks give each phase its
 * share. Between two marks the bar moves with the clock toward the next mark but never passes it, so it never jumps
 * back; when a mark comes early the bar catches up (eased by the caller).
 */
public final class Timeline {
    /** The mark that ends loading: every resource listener of the first load has applied. */
    public static final String END = "loaded.full";

    private static final Map<String, Double> NOW = new LinkedHashMap<>();
    private static final List<String> PREV_NAMES = new ArrayList<>();
    private static final List<Double> PREV_TIMES = new ArrayList<>();
    private static double prevEnd = -1;
    private static Path file;

    private Timeline() {
    }

    static synchronized void load(Path dir) {
        file = dir.resolve("timeline.txt");
        try {
            if (!Files.isRegularFile(file)) {
                return;
            }
            for (String line : Files.readAllLines(file)) {
                String[] p = line.trim().split("\\s+");
                if (p.length != 2 || p[0].startsWith("#")) {
                    continue;
                }
                double t = Double.parseDouble(p[1]);
                PREV_NAMES.add(p[0]);
                PREV_TIMES.add(t);
                if (p[0].equals(END)) {
                    prevEnd = t;
                }
            }
            // Keep them in time order (marks come from several threads).
            sortPrev();
        } catch (IOException | RuntimeException e) {
            PREV_NAMES.clear();
            PREV_TIMES.clear();
            prevEnd = -1;
        }
    }

    private static void sortPrev() {
        Integer[] idx = new Integer[PREV_NAMES.size()];
        for (int i = 0; i < idx.length; i++) {
            idx[i] = i;
        }
        java.util.Arrays.sort(idx, (a, b) -> Double.compare(PREV_TIMES.get(a), PREV_TIMES.get(b)));
        List<String> n = new ArrayList<>();
        List<Double> t = new ArrayList<>();
        for (Integer i : idx) {
            n.add(PREV_NAMES.get(i));
            t.add(PREV_TIMES.get(i));
        }
        PREV_NAMES.clear();
        PREV_NAMES.addAll(n);
        PREV_TIMES.clear();
        PREV_TIMES.addAll(t);
    }

    public static synchronized void mark(String name, double t) {
        NOW.putIfAbsent(name, t);
    }

    public static synchronized double get(String name) {
        Double d = NOW.get(name);
        return d == null ? -1 : d;
    }

    /** True when the last launch left a complete timeline to weight the bar with. */
    public static synchronized boolean known() {
        return prevEnd > 0;
    }

    public static synchronized boolean done() {
        return NOW.containsKey(END);
    }

    /** Expected seconds from JVM start to everything loaded, from the last launch (-1 when unknown). */
    public static synchronized double expectedEnd() {
        return prevEnd;
    }

    /** Fraction of the whole load done at {@code now} (seconds since JVM start), 0..1, or -1 when unknown. */
    public static synchronized float fraction(double now) {
        if (NOW.containsKey(END)) {
            return 1f;
        }
        if (prevEnd <= 0) {
            return -1f;
        }
        // The latest phase reached this launch, by its place in last launch's order.
        int k = -1;
        for (int i = 0; i < PREV_NAMES.size(); i++) {
            if (NOW.containsKey(PREV_NAMES.get(i))) {
                k = i;
            }
        }
        double base = k < 0 ? 0 : PREV_TIMES.get(k);
        double reachedAt = k < 0 ? 0 : NOW.get(PREV_NAMES.get(k));
        double next = prevEnd;
        for (int i = k + 1; i < PREV_NAMES.size(); i++) {
            if (PREV_TIMES.get(i) > base) {
                next = PREV_TIMES.get(i);
                break;
            }
        }
        double seg = Math.max(1e-3, next - base);
        double x = Math.max(0, now - reachedAt) / seg;
        // Linear up to 90% of the phase, then creep toward its end without reaching it.
        double g = x <= 0.9 ? x : 0.9 + 0.095 * (1 - Math.exp(-(x - 0.9) * 4));
        return (float) Math.min(0.999, (base + seg * g) / prevEnd);
    }

    /** Writes this launch's marks for the next launch. Called once everything has loaded. */
    public static synchronized void save() {
        if (file == null || !NOW.containsKey(END)) {
            return;
        }
        StringBuilder sb = new StringBuilder("# Antimatter boot timeline of the last launch, seconds since JVM start\n");
        for (Map.Entry<String, Double> e : NOW.entrySet()) {
            sb.append(e.getKey()).append(' ').append(String.format(Locale.ROOT, "%.3f", e.getValue())).append('\n');
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("timeline.txt.tmp");
            Files.writeString(tmp, sb.toString());
            Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Instant.log("could not save the boot timeline: " + e);
        }
    }
}
