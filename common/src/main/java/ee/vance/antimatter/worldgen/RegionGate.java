package ee.vance.antimatter.worldgen;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.sim.ForeignMixins;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

/**
 * Lets the features step leave the single worldgen queue of its dimension without changing what it writes.
 *
 * <p>The game runs every features step of a dimension on one thread, so two steps never overlap. A features step of
 * chunk C writes blocks, heightmaps, ticks, entities and block entities into the 3 by 3 chunks around C, and it changes
 * the pieces of the structure starts C references (some pieces remember the first chunk that placed them). So each step
 * claims those 9 chunks and those starts. Steps whose claims are apart touch nothing in common and run at once on the
 * worker pool; steps whose claims meet run one after the other in the order the queue handed them over, exactly as the
 * queue would have run them. The steps of other chunks that read those chunks while a features step could still write
 * them (light initialisation: its own chunk, mob spawning: its 3 by 3) take claims too. Everything else on the queue
 * needs the chunk past its features already (the game's own dependencies), so it cannot meet a running step.
 *
 * <p>One gate per dimension, as the game has one queue per dimension. Every step knows how many earlier steps it still
 * waits for; the last of them starts it. Nothing here blocks a thread.
 */
public final class RegionGate {
    static final String TASKS = "net.minecraft.world.level.chunk.status.ChunkStatusTasks";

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

    private static final class Job {
        final Kind kind;
        final long pos;
        /** Chunks the step may write, chunks it may only read, structure starts it may change. */
        final long[] writes;
        final long[] reads;
        final long[] starts;
        final Supplier<CompletableFuture<ChunkAccess>> body;
        final CompletableFuture<ChunkAccess> result = new CompletableFuture<>();
        /** Earlier steps that are not done and meet this one; the later steps this one holds up. */
        int before;
        ArrayList<Job> after;
        /** The last step that counted this one: a pair that meets in several chunks counts once. */
        Job counted;

        Job(Kind kind, long pos, long[] writes, long[] reads, long[] starts, Supplier<CompletableFuture<ChunkAccess>> body) {
            this.kind = kind;
            this.pos = pos;
            this.writes = writes;
            this.reads = reads;
            this.starts = starts;
            this.body = body;
        }
    }

    private static final long[] NONE = new long[0];
    private static final Map<ServerLevel, RegionGate> GATES = new WeakHashMap<>();
    private static volatile boolean checked;
    private static volatile int peak;

    /** Steps that are not done, by the chunks they write, the chunks they read and the starts they change. */
    private final Long2ObjectOpenHashMap<ArrayList<Job>> writers = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<ArrayList<Job>> readers = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<ArrayList<Job>> changers = new Long2ObjectOpenHashMap<>();
    private volatile int open;
    private int features;

    private RegionGate(int reach) {
        this.reach = reach;
    }

    public static RegionGate of(ServerLevel level) {
        synchronized (GATES) {
            return GATES.computeIfAbsent(level, l -> new RegionGate(reach(l)));
        }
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

    /** True while a step waits or runs: the steps that take claims must keep taking them. */
    public boolean busy() {
        return open > 0;
    }

    /**
     * How far the features steps of this dimension read. The game's own features stay inside the 3 by 3 chunks they may
     * write (its developers get a warning otherwise); other features may look past them. So it is 1 with the game's
     * features alone and 2 with anybody else's, and it grows with the first read that goes further. Reads are shared,
     * a step waits only when its reads meet another's writes.
     */
    private volatile int reach;
    private static final LongAdder FAR = new LongAdder();

    private static int reach(ServerLevel level) {
        for (var key : java.util.List.of(net.minecraft.core.registries.Registries.FEATURE, net.minecraft.core.registries.Registries.PLACED_FEATURE, net.minecraft.core.registries.Registries.STRUCTURE)) {
            var known = level.registryAccess().lookupOrThrow(key).keySet();
            for (var id : known) {
                if (!id.getNamespace().equals("minecraft")) {
                    return 2;
                }
            }
        }
        return 1;
    }

    /** A step read a chunk this far away although it may only write closer ones. */
    public void farRead(int distance) {
        FAR.increment();
        if (distance > reach) {
            synchronized (this) {
                reach = Math.max(reach, distance);
            }
        }
    }

    /** The 9 chunks a features step of {@code pos} may write (the game's write radius 1). */
    public static long[] around(ChunkPos pos) {
        return ring(pos, -1, 1);
    }

    /** The chunks a features step of {@code pos} may read but not write. */
    public long[] beyond(ChunkPos pos) {
        int r = reach;
        return r <= 1 ? NONE : ring(pos, 1, r);
    }

    /** The 8 chunks next to {@code pos}. */
    public static long[] beside(ChunkPos pos) {
        return ring(pos, 0, 1);
    }

    /** The chunks further away than {@code inner} and at most {@code outer}. */
    private static long[] ring(ChunkPos pos, int inner, int outer) {
        long[] out = new long[(2 * outer + 1) * (2 * outer + 1) - (inner < 0 ? 0 : (2 * inner + 1) * (2 * inner + 1))];
        int i = 0;
        for (int dx = -outer; dx <= outer; dx++) {
            for (int dz = -outer; dz <= outer; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) > inner) {
                    out[i++] = ChunkPos.pack(pos.x() + dx, pos.z() + dz);
                }
            }
        }
        return out;
    }

    /** The structure starts {@code chunk} references (the starts its features step places pieces of). */
    public static long[] starts(ChunkAccess chunk) {
        LongOpenHashSet s = null;
        for (LongSet refs : chunk.getAllReferences().values()) {
            if (!refs.isEmpty()) {
                if (s == null) {
                    s = new LongOpenHashSet();
                }
                s.addAll(refs);
            }
        }
        return s == null ? NONE : s.toLongArray();
    }

    /**
     * Runs {@code body} (a step of the game) once every earlier step that meets it is done. {@code pooled}: on the
     * worker pool (features). Otherwise on the calling thread when it can start at once, on the pool when it has to wait.
     */
    public CompletableFuture<ChunkAccess> run(Kind kind, long pos, long[] writes, long[] reads, long[] starts, boolean pooled,
                                              Supplier<CompletableFuture<ChunkAccess>> body) {
        Job job = new Job(kind, pos, writes, reads, starts, body);
        synchronized (this) {
            enter(job);
            if (job.before > 0) {
                kind.waited.increment();
                return job.result;
            }
        }
        if (pooled) {
            pool(job);
        } else {
            kind.inline.increment();
            exec(job);
        }
        return job.result;
    }

    /** Takes the claims and counts the earlier steps that meet them. */
    private void enter(Job j) {
        open++;
        if (j.kind == Kind.FEATURES && ++features > peak) {
            peak = features;   // how many are open, not how many run: a figure for the test command
        }
        for (long c : j.writes) {
            meet(j, writers.get(c));
            meet(j, readers.get(c));
        }
        for (long c : j.reads) {
            meet(j, writers.get(c));
        }
        for (long s : j.starts) {
            meet(j, changers.get(s));
        }
        add(writers, j.writes, j);
        add(readers, j.reads, j);
        add(changers, j.starts, j);
    }

    private static void meet(Job j, ArrayList<Job> earlier) {
        if (earlier == null) {
            return;
        }
        for (int i = 0; i < earlier.size(); i++) {
            Job e = earlier.get(i);
            if (e.counted != j) {
                e.counted = j;
                if (e.after == null) {
                    e.after = new ArrayList<>();
                }
                e.after.add(j);
                j.before++;
            }
        }
    }

    private static void add(Long2ObjectOpenHashMap<ArrayList<Job>> map, long[] keys, Job j) {
        for (long k : keys) {
            ArrayList<Job> l = map.get(k);
            if (l == null) {
                map.put(k, l = new ArrayList<>(4));
            }
            l.add(j);
        }
    }

    private static void drop(Long2ObjectOpenHashMap<ArrayList<Job>> map, long[] keys, Job j) {
        for (long k : keys) {
            ArrayList<Job> l = map.get(k);
            l.remove(j);
            if (l.isEmpty()) {
                map.remove(k);
            }
        }
    }

    private void pool(Job j) {
        j.kind.pooled.increment();
        Util.backgroundExecutor().execute(() -> exec(j));
    }

    private void exec(Job j) {
        CompletableFuture<ChunkAccess> f;
        long t0 = System.nanoTime();
        try {
            f = j.body.get();
        } catch (Throwable t) {
            release(j);
            // A step that throws here would have thrown on the worldgen queue too; steps at once stop for the session.
            Guard.fail(Feature.WORLDGEN_FEATURES, t);
            j.result.completeExceptionally(t);
            return;
        }
        j.kind.ns.add(System.nanoTime() - t0);
        // The step's own writes are done once the body returns (the light engine part that follows reads the chunk on
        // the light thread, as in the game).
        release(j);
        f.whenComplete((c, t) -> {
            if (t != null) {
                j.result.completeExceptionally(t);
            } else {
                j.result.complete(c);
            }
        });
    }

    private void release(Job j) {
        ArrayList<Job> ready = null;
        synchronized (this) {
            drop(writers, j.writes, j);
            drop(readers, j.reads, j);
            drop(changers, j.starts, j);
            open--;
            if (j.kind == Kind.FEATURES) {
                features--;
            }
            if (j.after != null) {
                for (Job n : j.after) {
                    if (--n.before == 0) {
                        if (ready == null) {
                            ready = new ArrayList<>(4);
                        }
                        ready.add(n);
                    }
                }
                j.after = null;
            }
        }
        if (ready != null) {
            for (Job n : ready) {
                pool(n);
            }
        }
    }

    // same order in the game's own single queue and here must give the same chunks if the claims are complete.

    public static String line() {
        String state = Feature.WORLDGEN_FEATURES.on() ? "on" : (Guard.blocked(Feature.WORLDGEN_FEATURES) ? "stepped aside" : "off");
        StringBuilder b = new StringBuilder("parallel features: ").append(state).append(";");
        for (Kind k : Kind.values()) {
            long n = k.pooled.sum() + k.inline.sum();
            b.append(String.format(" %s %d on the pool %d in place %d waited %d (%.2f ms each)", k.label, n, k.pooled.sum(),
                    k.inline.sum(), k.waited.sum(), n == 0 ? 0.0 : k.ns.sum() / 1e6 / n));
        }
        return b.append(", most open at once ").append(peak).append(", reads past the claims ").append(FAR.sum()).toString();
    }
}
