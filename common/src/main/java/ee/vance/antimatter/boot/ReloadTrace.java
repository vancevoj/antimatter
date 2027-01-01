package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ReloadInstance;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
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
    private final Map<PreparableReloadListener, Entry> byListener = new IdentityHashMap<>();
    private Entry last;
    private volatile long endNs = -1;

    public static final class Entry {
        public final String name;
        public final String owner;
        public final int index;
        volatile long prepDoneNs = -1;
        volatile long doneNs = -1;
        volatile long applyStartNs = -1;
        volatile long applyEndNs = -1;
        final AtomicLong bgBusyNs = new AtomicLong();
        final AtomicLong gamePrepNs = new AtomicLong();
        final AtomicLong applyNs = new AtomicLong();

        public void markDone() {
            doneNs = System.nanoTime();
        }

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

    /** Called at the start of every SimpleReloadInstance.create. */
    public static void begin(List<? extends PreparableReloadListener> listeners, String kind) {
        if (!Feature.BOOT_PROBE.on()) {
            return;
        }
        ReloadTrace t = new ReloadTrace(kind);
        BUILDING.set(t);
    }

    /** Called when create returns: the trace finishes with the reload. */
    public static void attach(ReloadInstance instance) {
        ReloadTrace t = BUILDING.get();
        BUILDING.remove();
        if (t == null || instance == null) {
            return;
        }
        t.finishWhen(instance.done());
    }

    /** Custom reload instances (the split first load) build their own traces. */
    public static ReloadTrace start(String kind) {
        return Feature.BOOT_PROBE.on() ? new ReloadTrace(kind) : null;
    }

    public void finishWhen(CompletableFuture<?> done) {
        done.whenComplete((r, ex) -> {
            endNs = System.nanoTime();
            // The kept trace must not pin the listeners: a server data load's listeners hold its recipes, tags,
            // advancements and functions (with the whole registry access), 12 kept reloads would keep 12 of those.
            synchronized (this) {
                byListener.clear();
                last = null;
            }
            synchronized (RECENT) {
                RECENT.addLast(this);
                while (RECENT.size() > 12) {
                    RECENT.removeFirst();
                }
            }
            try {
                for (String line : table(40)) {
                    Log.info(line);
                }
            } catch (Throwable ignored) {
            }
        });
    }

    public synchronized Entry entry(PreparableReloadListener l) {
        Entry e = byListener.get(l);
        if (e == null) {
            e = new Entry(l, entries.size());
            byListener.put(l, e);
            entries.add(e);
        }
        last = e;
        return e;
    }

    // ---- hooks used by the SimpleReloadInstance mixin (current thread is building the instance) ----

    public static PreparableReloadListener.PreparationBarrier barrier(PreparableReloadListener.PreparationBarrier b, PreparableReloadListener l) {
        ReloadTrace t = BUILDING.get();
        return t == null ? b : t.wrapBarrier(b, l);
    }

    public static Executor background(Executor e, PreparableReloadListener l) {
        ReloadTrace t = BUILDING.get();
        return t == null ? e : t.wrapBackground(e, l);
    }

    public static Executor game(Executor e, PreparableReloadListener l) {
        ReloadTrace t = BUILDING.get();
        return t == null ? e : t.wrapGame(e, l);
    }

    public static <F extends CompletableFuture<?>> F future(F f) {
        ReloadTrace t = BUILDING.get();
        if (t != null && t.last != null && f != null) {
            Entry e = t.last;
            f.whenComplete((r, ex) -> e.doneNs = System.nanoTime());
        }
        return f;
    }

    // ---- wrappers ----

    public PreparableReloadListener.PreparationBarrier wrapBarrier(PreparableReloadListener.PreparationBarrier b, PreparableReloadListener l) {
        return new TracedBarrier(this, entry(l), b);
    }

    /** Barrier wrapper that remembers its listener, so later hooks can find the trace entry. */
    public static final class TracedBarrier implements PreparableReloadListener.PreparationBarrier {
        final ReloadTrace trace;
        final Entry entry;
        final PreparableReloadListener.PreparationBarrier delegate;

        TracedBarrier(ReloadTrace trace, Entry entry, PreparableReloadListener.PreparationBarrier delegate) {
            this.trace = trace;
            this.entry = entry;
            this.delegate = delegate;
        }

        @Override
        public <T> CompletableFuture<T> wait(T value) {
            if (entry.prepDoneNs < 0) {
                entry.prepDoneNs = System.nanoTime();
            }
            return delegate.wait(value);
        }
    }

    /** Background executor actually handed to a listener (vanilla skips the per listener one when not profiling). */
    public static Executor backgroundFor(PreparableReloadListener.PreparationBarrier b, Executor ex) {
        if (b instanceof TracedBarrier tb) {
            return tb.trace.wrapBackground(ex, tb.entry);
        }
        return ex;
    }

    public Executor wrapBackground(Executor ex, PreparableReloadListener l) {
        return wrapBackground(ex, entry(l));
    }

    Executor wrapBackground(Executor ex, Entry e) {
        return r -> ex.execute(() -> {
            long s = System.nanoTime();
            try {
                r.run();
            } finally {
                e.bgBusyNs.addAndGet(System.nanoTime() - s);
            }
        });
    }

    public Executor wrapGame(Executor ex, PreparableReloadListener l) {
        Entry e = entry(l);
        return r -> ex.execute(() -> {
            long s = System.nanoTime();
            try {
                r.run();
            } finally {
                long end = System.nanoTime();
                if (e.prepDoneNs < 0) {
                    e.gamePrepNs.addAndGet(end - s);
                } else {
                    if (e.applyStartNs < 0) {
                        e.applyStartNs = s;
                    }
                    e.applyEndNs = end;
                    e.applyNs.addAndGet(end - s);
                }
            }
        });
    }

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
