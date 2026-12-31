package ee.vance.antimatter.light;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.lightengine.LevelLightAccess;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.lighting.LevelLightEngine;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Client light off the render thread (light.engine.client). Vanilla runs the client's light work in the frame, on the
 * render thread, however much there is (a mass edit is one long frame). Here the frame's light call runs the work for
 * at most a small budget; what is left continues on a light worker while the frame goes on, and lands (published map,
 * remesh marks) in a later frame.
 *
 * <p>Exact values: the worker continues the very same run (same queues, same order). While it runs, nothing may change
 * its input: every change to the client's light engine (block checks, section status, light data from the server,
 * chunk light switches) and to the client's blocks (a chunk's setBlockState, chunk data, chunk drops, view changes)
 * first waits for the run in flight. So each run sees exactly what vanilla's run would have seen, in the same order.
 *
 * <p>Timing: a section whose blocks changed while light work is pending keeps its old mesh until that light lands (the
 * new blocks appear together with their light, never with stale light). Work that fits the budget lands in the same
 * frame, as in vanilla; only bigger batches land one or more frames later. Held marks are kept once per section (a
 * mass edit marks each section dozens of times; marking it once with the flags OR'ed leaves it in the same state).
 */
public final class ClientLight {
    /** Render-thread light time per frame before the rest goes to the worker. */
    private static final long BUDGET_NS = 1000L * 1000L;

    private static ExecutorService worker;
    private static volatile Thread workerThread;
    /** The client's light engine (the current level's). */
    private static volatile LevelLightEngine engine;
    private static LightRun blockRun;
    private static LightRun skyRun;
    /** The batch on the worker, or null. Written on the render thread only. */
    private static volatile Batch flying;
    /** Remesh marks held while light work is pending: section x, y, z packed, and the re-render-on-main-thread flag. */
    private static Long2BooleanOpenHashMap held = new Long2BooleanOpenHashMap();
    /** Set while this class applies marks itself, so they are not held again. */
    private static boolean landing;
    private static DirtySink sink;
    private static volatile Thread renderThread;
    /** The batch the worker is running (worker thread only). */
    private static Batch workerBatch;

    /** The renderer's own remesh call (LevelRenderer.setSectionDirty with its flag). */
    public interface DirtySink {
        void dirty(int x, int y, int z, boolean onMainThread);
    }

    private static final class Batch {
        final LevelLightEngine engine;
        final LightRun block;
        final LightRun sky;
        final LongArrayList notices = new LongArrayList();
        final Long2BooleanOpenHashMap release;
        final long since = System.nanoTime();
        CompletableFuture<Void> done;
        Throwable error;
        long ns;
        int updates;

        Batch(LevelLightEngine engine, LightRun block, LightRun sky, Long2BooleanOpenHashMap release) {
            this.engine = engine;
            this.block = block;
            this.sky = sky;
            this.release = release;
        }
    }

    private ClientLight() {
    }

    /** A new client level's light engine (ClientChunkCache constructor). The previous level's batch is finished first. */
    public static void register(LevelLightEngine e, DirtySink dirtySink) {
        await();
        renderThread = Thread.currentThread();
        held.clear();
        engine = e;
        sink = dirtySink;
        blockRun = skyRun = null; // without light.engine.block, sky and remesh their patches are not in: vanilla lights then
        if ((Object) e instanceof LevelLightAccess a) {
            blockRun = a.antimatter$blockEngine() instanceof RunHolder h ? h.antimatter$run() : null;
            skyRun = a.antimatter$skyEngine() instanceof RunHolder h ? h.antimatter$run() : null;
        }
    }

    /**
     * The world is being left (the renderer still has it): the batch in flight lands now, and nothing here keeps the old
     * world in memory. Without this a batch started in the last frame landed when the next world was made, on a renderer
     * without a world.
     */
    public static void leave() {
        await();
        held.clear();
        engine = null;
        sink = null;
        blockRun = null;
        skyRun = null;
    }

    public static boolean isClient(LevelLightEngine e) {
        return e == engine;
    }

    private static boolean active() {
        return LightEngines.clientActive() && (blockRun == null || blockRun.active()) && (skyRun == null || skyRun.active())
                && (blockRun != null || skyRun != null);
    }

    public static boolean onWorker() {
        return Thread.currentThread() == workerThread;
    }

    public static boolean inFlight() {
        return flying != null;
    }

    /**
     * The worker is still at it, and not for long yet: what only waits in a queue (the server's light data, taken in order
     * and only here) can wait for the next frame, instead of the frame waiting for the worker.
     */
    public static boolean busy() {
        Batch b = flying;
        return b != null && !b.done.isDone() && System.nanoTime() - b.since < 100_000_000L;
    }

    private static final java.lang.management.ThreadMXBean MX = java.lang.management.ManagementFactory.getThreadMXBean();

    /**
     * The frame's light call on the client engine (render thread). Returns the updates made, or -1 for vanilla's own
     * runLightUpdates (nothing to do, or this part is off).
     */
    public static int run(LevelLightEngine e) {
        if (e != engine) {
            return -1;
        }
        return step(e);
    }

    private static int step(LevelLightEngine e) {
        Batch gone = abandoned;
        if (gone != null) {
            if (!gone.done.isDone()) {
                return 0; // an abandoned batch still runs the engine on the worker: no light run here beside it
            }
            abandoned = null;
        }
        if (flying != null) {
            if (!flying.done.isDone()) {
                return 0; // still on the worker: nothing changed since it started (changes wait for it)
            }
            land();
        }
        if (!active() || !(blockRun != null && blockRun.hasWork() || skyRun != null && skyRun.hasWork())) {
            int n = held.size();
            releaseHeld();
            return -1;
        }
        long t0 = System.nanoTime();
        long deadline = t0 + BUDGET_NS;
        int n = 0;
        LightRun pausedBlock = null;
        int r = blockRun == null ? 0 : stepOrVanilla(blockRun, deadline, e, true);
        if (r == LightRun.PAUSED) {
            pausedBlock = blockRun;
        } else {
            n += r;
            int r2 = skyRun == null ? 0 : stepOrVanilla(skyRun, deadline, e, false);
            if (r2 != LightRun.PAUSED) {
                n += r2;
                int h = held.size();
                releaseHeld();
                return n;
            }
        }
        submit(e, pausedBlock, System.nanoTime() - t0);
        return n;
    }

    /** One engine's step; a failure hands the rest to vanilla's code at once (same thread, same order). */
    private static int stepOrVanilla(LightRun run, long deadline, LevelLightEngine e, boolean block) {
        int r = run.step(deadline);
        if (r == LightRun.FAILED) {
            LevelLightAccess a = (LevelLightAccess) e;
            return (block ? a.antimatter$blockEngine() : a.antimatter$skyEngine()).runLightUpdates();
        }
        return r;
    }

    private static void submit(LevelLightEngine e, LightRun pausedBlock, long inlineNs) {
        if (worker == null) {
            worker = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "Antimatter light");
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY); // not the render thread's, which it would take over
                workerThread = t;
                return t;
            });
        }
        Batch b = new Batch(e, pausedBlock, skyRun, held);
        held = new Long2BooleanOpenHashMap();
        b.done = new CompletableFuture<>();
        flying = b;
        LightStats.inlineBeforeWorker(inlineNs);
        worker.execute(() -> {
            work(b);
            b.done.complete(null);
        });
    }

    /** On the worker: the rest of the run, then the sky engine's whole run, each with vanilla's publishing. */
    private static void work(Batch b) {
        long t0 = System.nanoTime();
        workerBatch = b;
        try {
            if (b.block != null) {
                b.updates += finish(b.block, b, true);
            }
            if (b.sky != null) {
                b.updates += finish(b.sky, b, false);
            }
        } catch (Throwable t) {
            b.error = t;
        } finally {
            workerBatch = null;
        }
        b.ns = System.nanoTime() - t0;
    }

    private static int finish(LightRun run, Batch b, boolean block) {
        int r = run.step(Long.MAX_VALUE);
        if (r == LightRun.FAILED) {
            LevelLightAccess a = (LevelLightAccess) b.engine;
            return (block ? a.antimatter$blockEngine() : a.antimatter$skyEngine()).runLightUpdates();
        }
        return r;
    }

    /** A remesh notice from the worker's publishing (ClientChunkCache.onLightUpdate): applied when the batch lands. */
    public static void notice(SectionPos pos) {
        Batch b = workerBatch;
        if (b != null) {
            b.notices.add(pos.asLong());
        }
    }

    /** The batch finished: its remesh notices and the marks it held go to the renderer (render thread). */
    private static void land() {
        Batch b = flying;
        flying = null;
        if (b.error != null) {
            Guard.fail(Feature.LIGHT_ENGINE_CLIENT, b.error);
            Log.warn("Light: the client light worker failed; the client lights on the render thread again");
        }
        LightStats.workerRan(b.ns, b.updates);
        if (b.engine != engine) {
            return; // a level that is gone
        }
        lastReleased = b.release.size();
        landing = true;
        try {
            DirtySink s = sink;
            for (int i = 0; i < b.notices.size(); i++) {
                long p = b.notices.getLong(i);
                s.dirty(SectionPos.x(p), SectionPos.y(p), SectionPos.z(p), false);
            }
            apply(b.release, s);
        } finally {
            landing = false;
        }
    }

    /**
     * Before anything changes the client's light input or engine: the batch in flight finishes first (render thread:
     * it lands too). Free when nothing is in flight.
     */
    public static void await() {
        Batch b = flying;
        if (b == null || onWorker()) {
            return;
        }
        if (!b.done.isDone()) {
            long t0 = System.nanoTime();
            if (!finished(b)) {
                abandon(b, System.nanoTime() - t0);
                return;
            }
            LightStats.awaited(System.nanoTime() - t0);
        }
        if (Thread.currentThread() == renderThread && flying == b) {
            land();
        }
    }

    /** A batch given up on whose worker may still run: the render thread runs no light beside it until it ends. */
    private static volatile Batch abandoned;

    /** Longest a change waits for the batch in flight (a batch normally lands in milliseconds). */
    private static final long AWAIT_LIMIT_NS = 10_000L * 1_000_000L;

    /** Waits for the batch, at most AWAIT_LIMIT_NS. False: it did not finish in time. */
    private static boolean finished(Batch b) {
        try {
            b.done.get(AWAIT_LIMIT_NS, java.util.concurrent.TimeUnit.NANOSECONDS);
            return true;
        } catch (java.util.concurrent.TimeoutException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return b.done.isDone();
        } catch (java.util.concurrent.ExecutionException e) {
            return true; // never completed exceptionally (errors travel in b.error), but done either way
        }
    }

    /**
     * The worker did not finish a batch in time: the client lights on the render thread again for this session (the
     * vanilla way) instead of waiting on. The marks the batch held go to the renderer now; the worker's stack goes to
     * the log. Only a stuck or pathological batch gets here.
     */
    private static void abandon(Batch b, long waitedNs) {
        Thread w = workerThread;
        IllegalStateException e = new IllegalStateException(String.format(java.util.Locale.ROOT,
                "the client light worker did not finish a batch in %.1f s (stack below: where the worker is)", waitedNs / 1e9));
        if (w != null) {
            e.setStackTrace(w.getStackTrace());
        }
        Guard.fail(Feature.LIGHT_ENGINE_CLIENT, e);
        if (Thread.currentThread() != renderThread || flying != b) {
            return;
        }
        flying = null;
        abandoned = b;
        landing = true;
        try {
            apply(b.release, sink);
        } finally {
            landing = false;
        }
    }

    /**
     * A section remesh (LevelRenderer.setSectionDirty, render thread). Held while light work is pending or in flight,
     * so the new blocks show together with their light; released when that light is published.
     */
    public static boolean hold(int x, int y, int z, boolean onMainThread) {
        if (landing || engine == null || !Feature.LIGHT_ENGINE_CLIENT.on() || Thread.currentThread() != renderThread) {
            return false;
        }
        if (flying == null && !(blockRun != null && blockRun.hasWork() || skyRun != null && skyRun.hasWork())) {
            return false;
        }
        // one mark per section, its flag the OR of the held ones: what marking it several times leaves on a section
        long k = SectionPos.asLong(x, y, z);
        held.put(k, onMainThread | held.get(k));
        return true;
    }

    private static int lastReleased;

    private static void apply(Long2BooleanOpenHashMap marks, DirtySink s) {
        for (var it = marks.long2BooleanEntrySet().fastIterator(); it.hasNext(); ) {
            var e = it.next();
            long p = e.getLongKey();
            s.dirty(SectionPos.x(p), SectionPos.y(p), SectionPos.z(p), e.getBooleanValue());
        }
    }
    private static volatile boolean countsMarks;

    /** The hold hook counts the remesh marks that reach the renderer (held ones when released, once per section). */
    public static boolean countsMarks() {
        return countsMarks;
    }

    public static void countMark() {
        if (!countsMarks) {
            countsMarks = true;
        }
        LightStats.dirtyMarks++;
        LightStats.abDirty();
    }

    private static void releaseHeld() {
        if (held.isEmpty()) {
            return;
        }
        landing = true;
        try {
            DirtySink s = sink;
            apply(held, s);
        } finally {
            landing = false;
            held.clear();
        }
    }
}
