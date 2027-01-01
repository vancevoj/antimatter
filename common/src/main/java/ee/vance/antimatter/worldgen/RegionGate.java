package ee.vance.antimatter.worldgen;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.sim.ForeignMixins;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

/**
 * Lets the features step leave vanilla's single worldgen queue without changing what it writes.
 *
 * <p>Vanilla runs every features step on one thread, so two steps never overlap. A features step of chunk C writes
 * blocks, heightmaps, ticks and block entities into the 3 by 3 chunks around C, and it mutates the pieces of the
 * structure starts C references (some pieces remember the first chunk that placed them). So each step claims those
 * 9 chunks and those starts. Steps whose claims are disjoint touch disjoint state and run at once on the worker
 * pool; steps whose claims meet run one after the other, in the order the worldgen queue handed them over, exactly
 * as the queue would have run them. The steps of other chunks that read those chunks while a features step could
 * still write them (light initialisation reads its own chunk, mob spawning reads its 3 by 3) take claims too, so
 * they also see the same blocks as in the serial order. Everything else on the queue needs the chunk past features
 * already (vanilla's dependencies), so it cannot meet a running step.
 *
 * <p>Nothing here blocks a thread: a step that cannot start yet waits in the list and is started by the release of
 * the step it waits for.
 */
public final class RegionGate {
    static final String TASKS = "net.minecraft.world.level.chunk.status.ChunkStatusTasks";

    private static final class Job {
        /** Chunks the step may write (exclusive) and chunks it may read (shared with other readers). */
        final long[] chunks;
        final long[] reads;
        final long[] starts;
        final Supplier<CompletableFuture<ChunkAccess>> body;
        final CompletableFuture<ChunkAccess> result = new CompletableFuture<>();
        final Kind kind;
        final long pos;
        final long queued = System.nanoTime();

        Job(Kind kind, long pos, long[] chunks, long[] reads, long[] starts, Supplier<CompletableFuture<ChunkAccess>> body) {
            this.kind = kind;
            this.pos = pos;
            this.reads = reads;
            this.chunks = chunks;
            this.starts = starts;
            this.body = body;
        }
    }

    public enum Kind {
        FEATURES("features"), LIGHT_INIT("light init"), SPAWN("spawn");

        final String label;
        final LongAdder pooled = new LongAdder();
        final LongAdder inline = new LongAdder();
        final LongAdder waited = new LongAdder();
        final LongAdder ns = new LongAdder();

        Kind(String label) {
            this.label = label;
        }
    }

    private static final long[] NONE = new long[0];
    private static final ArrayDeque<Job> WAITING = new ArrayDeque<>();
    private static final LongOpenHashSet BUSY_CHUNKS = new LongOpenHashSet();
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap BUSY_READS = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    private static final LongOpenHashSet BUSY_STARTS = new LongOpenHashSet();
    private static int running;
    private static int peakRunning;
    private static int runningFeatures;
    private static int peakFeatures;
    private static volatile boolean checked;

    private RegionGate() {
    }

    /** Whether new features steps may leave the queue. */
    public static boolean active() {
        if (!Feature.WORLDGEN_FEATURES.on()) {
            return false;
        }
        if (!checked) {
            check();
        }
        return Feature.WORLDGEN_FEATURES.on();
    }

    private static synchronized void check() {
        if (checked) {
            return;
        }
        try {
            String other = ForeignMixins.touching(TASKS, Set.of("generateFeatures", "initializeLight", "generateSpawn"));
            if (other != null) {
                Guard.disable(Feature.WORLDGEN_FEATURES, "another mod changes the features, light or spawn step (" + other + ")");
            }
            String land = ForeignLand.first();
            if (land != null) {
                Guard.disable(Feature.WORLDGEN_FEATURES, "another mod has kinds of features or structures of its own (" + land + "), they are placed one after the other as in the game");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_FEATURES, t);
        }
        checked = true;
    }

    /** True while a step is waiting or running: the steps that take claims must keep taking them. */
    public static synchronized boolean busy() {
        return running > 0 || !WAITING.isEmpty();
    }

    /** The 9 chunks a features step of {@code pos} may write (vanilla's write radius 1). */
    public static long[] around(ChunkPos pos) {
        return around(pos, 1);
    }

    /**
     * How far a features step may read: vanilla's region lets it read any chunk it holds, and some features (mods'
     * fallen logs, for one) look past the 3 by 3 they write. Reads are shared, so two steps whose reads meet still run
     * at once; a step waits only when its reads meet another's writes.
     */
    public static final int READ_RADIUS = Math.max(1, 2);

    /** The chunks within {@code r} of {@code pos}. */
    public static long[] around(ChunkPos pos, int r) {
        long[] out = new long[(2 * r + 1) * (2 * r + 1)];
        int i = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                out[i++] = ChunkPos.asLong(pos.x + dx, pos.z + dz);
            }
        }
        return out;
    }

    /** The structure starts {@code chunk} references (the starts its features step places pieces of). */
    public static long[] starts(ChunkAccess chunk) {
        LongOpenHashSet s = new LongOpenHashSet();
        for (LongSet refs : chunk.getAllReferences().values()) {
            s.addAll(refs);
        }
        return s.isEmpty() ? NONE : s.toLongArray();
    }

    /**
     * Runs {@code body} (a vanilla step) once its claims are free and every earlier step that meets them is done.
     * {@code pooled}: run it on the worker pool (features). Otherwise it runs on the calling thread when it can start
     * at once, and on the pool when it has to wait.
     */
    public static CompletableFuture<ChunkAccess> run(Kind kind, long pos, long[] chunks, long[] reads, long[] starts, boolean pooled,
                                                     Supplier<CompletableFuture<ChunkAccess>> body) {
        Job job = new Job(kind, pos, chunks, reads, starts, body);
        List<Job> ready;
        boolean now;
        synchronized (RegionGate.class) {
            now = !pooled && free(job);
            if (now) {
                mark(job);
            } else {
                WAITING.addLast(job);
                ready = pump();
                start(ready);
            }
        }
        if (now) {
            kind.inline.increment();
            exec(job);
        }
        return job.result;
    }

    private static boolean free(Job j) {
        if (meetsBusy(j)) {
            return false;
        }
        for (Job w : WAITING) {
            if (overlaps(j.chunks, w.chunks) || overlaps(j.chunks, w.reads) || overlaps(j.reads, w.chunks) || overlaps(j.starts, w.starts)) {
                return false;
            }
        }
        return true;
    }

    private static boolean overlaps(long[] a, long[] b) {
        for (long x : a) {
            for (long y : b) {
                if (x == y) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether a step meets a running one: its writes meet their writes or reads, its reads meet their writes, or a start is shared. */
    private static boolean meetsBusy(Job j) {
        for (long c : j.chunks) {
            if (BUSY_CHUNKS.contains(c) || BUSY_READS.containsKey(c)) {
                return true;
            }
        }
        for (long c : j.reads) {
            if (BUSY_CHUNKS.contains(c)) {
                return true;
            }
        }
        for (long st : j.starts) {
            if (BUSY_STARTS.contains(st)) {
                return true;
            }
        }
        return false;
    }

    /** The same against the claims of earlier steps still waiting. */
    private static boolean meetsReserved(Job j, LongOpenHashSet w, LongOpenHashSet r, LongOpenHashSet st) {
        for (long c : j.chunks) {
            if (w.contains(c) || r.contains(c)) {
                return true;
            }
        }
        for (long c : j.reads) {
            if (w.contains(c)) {
                return true;
            }
        }
        for (long x : j.starts) {
            if (st.contains(x)) {
                return true;
            }
        }
        return false;
    }

    private static void mark(Job j) {
        for (long c : j.chunks) {
            BUSY_CHUNKS.add(c);
        }
        for (long c : j.reads) {
            BUSY_READS.addTo(c, 1);
        }
        for (long s : j.starts) {
            BUSY_STARTS.add(s);
        }
        running++;
        if (j.kind == Kind.FEATURES) {
            runningFeatures++;
            if (runningFeatures > peakFeatures) {
                peakFeatures = runningFeatures;
            }
        }
        if (running > peakRunning) {
            peakRunning = running;
        }
    }

    private static void unmark(Job j) {
        for (long c : j.chunks) {
            BUSY_CHUNKS.remove(c);
        }
        for (long c : j.reads) {
            if (BUSY_READS.addTo(c, -1) == 1) {
                BUSY_READS.remove(c);
            }
        }
        for (long s : j.starts) {
            BUSY_STARTS.remove(s);
        }
        running--;
        if (j.kind == Kind.FEATURES) {
            runningFeatures--;
        }
    }

    /** Takes every waiting step that meets neither a running step nor an earlier waiting one, in queue order. */
    private static List<Job> pump() {
        List<Job> out = null;
        LongOpenHashSet resChunks = null;
        LongOpenHashSet resReads = null;
        LongOpenHashSet resStarts = null;
        for (Iterator<Job> it = WAITING.iterator(); it.hasNext(); ) {
            Job j = it.next();
            boolean blocked = meetsBusy(j) || (resChunks != null && meetsReserved(j, resChunks, resReads, resStarts));
            if (!blocked) {
                it.remove();
                mark(j);
                if (out == null) {
                    out = new ArrayList<>(4);
                }
                out.add(j);
            } else {
                if (resChunks == null) {
                    resChunks = new LongOpenHashSet();
                    resReads = new LongOpenHashSet();
                    resStarts = new LongOpenHashSet();
                }
                for (long c : j.chunks) {
                    resChunks.add(c);
                }
                for (long c : j.reads) {
                    resReads.add(c);
                }
                for (long s : j.starts) {
                    resStarts.add(s);
                }
            }
        }
        return out;
    }

    private static void start(List<Job> ready) {
        if (ready == null) {
            return;
        }
        for (Job j : ready) {
            if (System.nanoTime() - j.queued > 50_000) {
                j.kind.waited.increment();
            }
            j.kind.pooled.increment();
            Util.backgroundExecutor().execute(() -> exec(j));
        }
    }

    private static void exec(Job j) {
        CompletableFuture<ChunkAccess> f;
        long t0 = System.nanoTime();
        try {
            f = j.body.get();
        } catch (Throwable t) {
            release(j);
            // A step that throws here would have thrown on the worldgen queue too; parallel steps stop for the session.
            Guard.fail(Feature.WORLDGEN_FEATURES, t);
            j.result.completeExceptionally(t);
            return;
        }
        j.kind.ns.add(System.nanoTime() - t0);
        // The step's own writes are done once the body returns (the light engine part that follows reads the chunk
        // on the light thread, as in vanilla).
        release(j);
        f.whenComplete((c, t) -> {
            if (t != null) {
                j.result.completeExceptionally(t);
            } else {
                j.result.complete(c);
            }
        });
    }

    private static void release(Job j) {
        synchronized (RegionGate.class) {
            unmark(j);
            start(pump());
        }
    }

    public static String line() {
        String state = Feature.WORLDGEN_FEATURES.on() ? "on" : (Guard.blocked(Feature.WORLDGEN_FEATURES) ? "stepped aside" : "off");
        StringBuilder b = new StringBuilder("parallel features: ").append(state).append(";");
        for (Kind k : Kind.values()) {
            long n = k.pooled.sum() + k.inline.sum();
            b.append(String.format(" %s %d pooled %d inline %d waited %d (%.2f ms avg)", k.label, n, k.pooled.sum(),
                    k.inline.sum(), k.waited.sum(), n == 0 ? 0.0 : k.ns.sum() / 1e6 / n));
        }
        synchronized (RegionGate.class) {
            b.append(", peak at once ").append(peakRunning).append(" (features ").append(peakFeatures).append(")");
        }
        return b.toString();
    }
}
