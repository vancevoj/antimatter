package ee.vance.antimatter.boot;

import net.minecraft.server.packs.resources.PreparableReloadListener;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Per listener timing of a resource reload (client resources and server data alike), without touching the
 * listeners themselves: only the barrier and the two executors handed to each listener are wrapped.
 *
 * <p>For each listener: when its preparation reached the barrier, how much background time it used,
 * how much game thread time it used before the barrier (NeoForge runs mod setup work there) and its apply
 * window on the game thread. Logged as one table when the reload finishes.
 */
public final class ReloadTrace {
    private static final ThreadLocal<ReloadTrace> BUILDING = new ThreadLocal<>();
    private static final Deque<ReloadTrace> RECENT = new ArrayDeque<>();

    public final String kind;
    public final long t0 = System.nanoTime();
    private final List<Entry> entries = new ArrayList<>();
    private volatile long endNs = -1;

    public static final class Entry {
        public final String name;
        public final String owner;
        public final int index;
        volatile long prepDoneNs = -1;
        volatile long doneNs = -1;
        final AtomicLong bgBusyNs = new AtomicLong();
        final AtomicLong gamePrepNs = new AtomicLong();
        final AtomicLong applyNs = new AtomicLong();

        Entry(PreparableReloadListener l, int index) {
            this.name = nameOf(l);
            this.owner = ModOwner.of(l.getClass());
            this.index = index;
        }
    }

    private ReloadTrace(String kind) {
        this.kind = kind;
    }

    public static String nameOf(PreparableReloadListener l) {
        String n;
        try {
            n = l.getName();
        } catch (Throwable t) {
            n = l.getClass().getName();
        }
        int slash = n.indexOf("/0x");
        if (slash > 0) {
            n = n.substring(0, slash);
        }
        if (n.contains("ClientModLoader")) {
            return "NeoForge mod loading";
        }
        if (n.contains("BrandingControl")) {
            return "NeoForge branding";
        }
        return n;
    }

    // ---- hooks used by the SimpleReloadInstance mixin (current thread is building the instance) ----

    // ---- wrappers ----

    private static double ms(long from, long to) {
        return from < 0 || to < 0 ? -1 : (to - from) / 1e6;
    }

    public synchronized List<String> table(int max) {
        List<String> out = new ArrayList<>();
        long barrier = -1;
        double bgSum = 0;
        double applySum = 0;
        for (Entry e : entries) {
            barrier = Math.max(barrier, e.prepDoneNs);
            bgSum += e.bgBusyNs.get() / 1e6;
            applySum += e.applyNs.get() / 1e6;
        }
        out.add(String.format("reload %s: %d listeners, %.0f ms wall, last preparation at %.0f ms, background %.0f ms, game thread apply %.0f ms",
                kind, entries.size(), ms(t0, endNs), ms(t0, barrier), bgSum, applySum));
        out.add(String.format("  %-3s %-44s %-18s %8s %8s %8s %8s %8s", "#", "listener", "mod", "prep@ms", "bg ms", "gprep", "apply ms", "done@ms"));
        List<Entry> sorted = new ArrayList<>(entries);
        sorted.sort(Comparator.comparingLong((Entry e) -> -(e.bgBusyNs.get() + e.applyNs.get() + e.gamePrepNs.get())));
        int shown = 0;
        for (Entry e : sorted) {
            if (shown++ >= max) {
                break;
            }
            out.add(String.format("  %-3d %-44s %-18s %8.0f %8.0f %8.0f %8.0f %8.0f", e.index, cut(e.name, 44), cut(e.owner, 18),
                    ms(t0, e.prepDoneNs), e.bgBusyNs.get() / 1e6, e.gamePrepNs.get() / 1e6, e.applyNs.get() / 1e6, ms(t0, e.doneNs)));
        }
        return out;
    }

    private static String cut(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n - 1) + "~";
    }

    public static List<ReloadTrace> recent() {
        synchronized (RECENT) {
            return new ArrayList<>(RECENT);
        }
    }
}
