package ee.vance.antimatter.boot;

import net.minecraft.Util;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.SimpleReloadInstance;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Unit;
import net.minecraft.util.profiling.InactiveProfiler;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

/**
 * A resource reload in two groups with vanilla semantics inside each group.
 *
 * <p>Vanilla ({@code SimpleReloadInstance}): every listener starts preparing at once, in registration order;
 * all of them meet at one barrier; then they apply one after another in registration order.
 *
 * <p>Here: every listener still starts preparing at once, in registration order, exactly as in vanilla.
 * The early group meets at its own barrier and applies in order; that is the whole first phase, and
 * {@link #done()} is its completion, so the loading screen ends there. The late group meets at a second
 * barrier and applies in order after the whole early group has applied. Inside each group the order of
 * applies is the vanilla order, and every late apply happens after every early apply, as in vanilla
 * (early listeners are all registered before the late ones that matter, see {@link Deferred#isEarly}).
 *
 * <p>What changes for a mod: its listener may finish preparing after FMLLoadCompleteEvent, and it applies
 * after the title screen opened. Nothing reaches the deferred state before it applies: world joins, screens
 * that are not known to be model free and resource reloads wait (see {@link Deferred}).
 */
public final class SplitReload extends net.minecraft.server.packs.resources.SimpleReloadInstance<Void> {
    private final Group early;
    private final Group late;
    private final CompletableFuture<Unit> earlyGate = new CompletableFuture<>();

    static final class Group {
        final String name;
        final CompletableFuture<Unit> allPrepared = new CompletableFuture<>();
        final Set<PreparableReloadListener> preparing = new HashSet<>();
        final List<CompletableFuture<?>> futures = new ArrayList<>();
        final AtomicInteger startedTasks = new AtomicInteger();
        final AtomicInteger doneTasks = new AtomicInteger();
        final AtomicInteger startedApplies = new AtomicInteger();
        final AtomicInteger doneApplies = new AtomicInteger();
        int count;
        CompletableFuture<List<Object>> done;

        Group(String name) {
            this.name = name;
        }

        float progress() {
            int arrived = count - preparing.size();
            float num = doneTasks.get() * 2f + doneApplies.get() * 2f + arrived;
            float den = startedTasks.get() * 2f + startedApplies.get() * 2f + count;
            return den <= 0 ? 1f : Math.min(1f, num / den);
        }
    }

    /**
     * @param earlyBackground executor for early preparations (the one vanilla would use)
     * @param lateBackground  executor for late preparations
     * @param game            the game thread executor (barrier bookkeeping and early applies)
     * @param lateGame        game thread executor for late listeners (time sliced per frame)
     */
    public SplitReload(ResourceManager rm, List<PreparableReloadListener> listeners, Predicate<PreparableReloadListener> isEarly,
                       Executor earlyBackground, Executor lateBackground, Executor game, Executor lateGame,
                       CompletableFuture<Unit> alsoWaitedFor, ReloadTrace trace) {
        this(rm, listeners, isEarly, earlyBackground, l -> lateBackground, game, l -> lateGame, lateGame, alsoWaitedFor, trace);
    }

    /** {@code lateBackgroundFor}: each late listener's preparation executor (need-time order, see NeedTime). */
    public SplitReload(ResourceManager rm, List<PreparableReloadListener> listeners, Predicate<PreparableReloadListener> isEarly,
                       Executor earlyBackground, java.util.function.Function<PreparableReloadListener, Executor> lateBackgroundFor,
                       Executor game, java.util.function.Function<PreparableReloadListener, Executor> lateGameFor, Executor lateGame,
                       CompletableFuture<Unit> alsoWaitedFor, ReloadTrace trace) {
        // A real SimpleReloadInstance with no listeners of its own (nothing starts there), so it can be what vanilla's
        // SimpleReloadInstance.create returns: every mod's hook on create's return sees this reload (QA: a null
        // return there broke a RETURN hook on the Infinity pack).
        super(Runnable::run, Runnable::run, rm, List.of(), nothing(), CompletableFuture.completedFuture(Unit.INSTANCE));
        early = new Group("early");
        late = new Group("late");
        List<Boolean> earlyFlags = new ArrayList<>();
        for (PreparableReloadListener l : listeners) {
            boolean e = isEarly.test(l);
            earlyFlags.add(e);
            (e ? early : late).preparing.add(l);
            (e ? early : late).count++;
        }
        if (early.preparing.isEmpty()) {
            early.allPrepared.complete(Unit.INSTANCE);
        }
        if (late.preparing.isEmpty()) {
            late.allPrepared.complete(Unit.INSTANCE);
        }
        CompletableFuture<?> prevEarly = alsoWaitedFor;
        CompletableFuture<?> prevLate = earlyGate;
        for (int i = 0; i < listeners.size(); i++) {
            PreparableReloadListener l = listeners.get(i);
            boolean e = earlyFlags.get(i);
            Group g = e ? early : late;
            CompletableFuture<?> prev = e ? prevEarly : prevLate;
            // The late group's barrier bookkeeping goes through the late queue, which is drained at the head of every
            // frame: vanilla's server wait loop in doWorldLoad renders frames without running the game executor's
            // tasks, and a join waiting there for the late group would otherwise wait forever.
            PreparableReloadListener.PreparationBarrier barrier = barrier(g, l, prev, e ? game : lateGame);
            Executor bg = counting(g, e ? earlyBackground : lateBackgroundFor.apply(l));
            Executor gameExec = applying(g, e ? game : lateGameFor.apply(l));
            if (trace != null) {
                barrier = trace.wrapBarrier(barrier, l);
                bg = trace.wrapBackground(bg, l);
                gameExec = trace.wrapGame(gameExec, l);
            }
            CompletableFuture<?> f = l.reload(barrier, rm, InactiveProfiler.INSTANCE, InactiveProfiler.INSTANCE, bg, gameExec);
            if (trace != null) {
                ReloadTrace.Entry entry = trace.entry(l);
                f.whenComplete((r, ex) -> entry.markDone());
            }
            g.futures.add(f);
            if (e) {
                prevEarly = f;
            } else {
                prevLate = f;
            }
        }
        early.done = Util.sequenceFailFast(early.futures);
        late.done = Util.sequenceFailFast(late.futures);
        early.done.whenComplete((r, ex) -> {
            if (ex != null) {
                earlyGate.completeExceptionally(ex);
            } else {
                earlyGate.complete(Unit.INSTANCE);
            }
        });
    }

    private static SimpleReloadInstance.StateFactory<Void> nothing() {
        return (barrier, rm, listener, bg, game) -> CompletableFuture.completedFuture(null);
    }

    private static PreparableReloadListener.PreparationBarrier barrier(Group g, PreparableReloadListener l, CompletableFuture<?> prev, Executor game) {
        return new PreparableReloadListener.PreparationBarrier() {
            @Override
            public <T> CompletableFuture<T> wait(T value) {
                game.execute(() -> {
                    g.preparing.remove(l);
                    if (g.preparing.isEmpty()) {
                        g.allPrepared.complete(Unit.INSTANCE);
                    }
                });
                return g.allPrepared.thenCombine(prev, (a, b) -> value);
            }
        };
    }

    private static Executor counting(Group g, Executor ex) {
        return r -> {
            g.startedTasks.incrementAndGet();
            ex.execute(() -> {
                try {
                    r.run();
                } finally {
                    g.doneTasks.incrementAndGet();
                }
            });
        };
    }

    private static Executor applying(Group g, Executor ex) {
        return r -> {
            g.startedApplies.incrementAndGet();
            ex.execute(() -> {
                try {
                    r.run();
                } finally {
                    g.doneApplies.incrementAndGet();
                }
            });
        };
    }

    /** First phase only: the loading screen waits for this. */
    @Override
    public CompletableFuture<?> done() {
        return early.done;
    }

    @Override
    public float getActualProgress() {
        return early.progress();
    }

    public CompletableFuture<?> lateDone() {
        return late.done;
    }

    public float lateProgress() {
        return late.progress();
    }

    public int earlyCount() {
        return early.count;
    }

    public int lateCount() {
        return late.count;
    }
}
