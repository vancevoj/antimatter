package ee.vance.antimatter.join;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.machine.Machine;

import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * join.strongholdRings: the stronghold ring search runs on a pool of its own.
 *
 * <p>Creating the overworld queues the ring search (128 biome searches, 0.4 s of CPU on a fast processor, seconds on a
 * slow one)
 * on the shared worker pool. The next level's chunk map then asks the chunk task sorter for its queues, a tiny task on
 * the same pool, and the server thread waits for it behind every ring search: 1.1 s parked in
 * {@code ChunkTaskPriorityQueueSorter.getProcessor} while the world opened. Here the ring searches go to
 * their own pool, so the sorter's task runs at once. Each search is the same pure function of its inputs (its random
 * source is forked before it is queued), and the list is combined in the same order: the same positions, only sooner
 * for everything queued behind them. Steps aside when another mod changes the ring search.
 *
 * <p>The pool is small (a quarter of the hardware threads): while a saved world opens nothing waits for the searches
 * and the CPU goes to what does. Whoever needs the positions before they are done (a new world's spawn area, every
 * chunk generation that places structures, {@code /locate}) grows the pool to the shared pool's size and runs the
 * searches still queued itself before it waits, so a new world gets them as fast as before.
 */
public final class StrongholdRings {
    private static volatile ThreadPoolExecutor pool;
    /** The pool's queue: searches nobody runs yet (a waiting caller takes them too). */
    private static final LinkedBlockingQueue<Runnable> QUEUE = new LinkedBlockingQueue<>();
    private static volatile Boolean foreign;

    private StrongholdRings() {
    }

    /** The executor the ring searches use: their own pool, or vanilla's when the feature is off or another mod hooks them. */
    public static Executor executor(Executor vanilla) {
        try {
            if (!Feature.JOIN_RINGS.on()) {
                return vanilla;
            }
            Boolean f = foreign;
            if (f == null) {
                String hit = ForeignPatches.touching("net/minecraft/world/level/chunk/ChunkGeneratorStructureState", "generateRingPositions");
                foreign = f = hit != null;
                if (hit != null) {
                    Guard.disable(Feature.JOIN_RINGS, "another mod changes the stronghold ring search: " + hit);
                    return vanilla;
                }
            }
            if (f) {
                return vanilla;
            }
            ThreadPoolExecutor p = pool;
            if (p == null) {
                synchronized (StrongholdRings.class) {
                    p = pool;
                    if (p == null) {
                        // a quarter of the hardware threads: nothing waits for the searches while a saved world opens, and
                        // fewer of them leave more of the CPU to what does (measured: 1 to 3 threads opened a world
                        // 0.45 to 0.6 s sooner than 10 at 12 threads); a new world's spawn area still gets them in time
                        int n = Math.max(1, Machine.THREADS / 4);
                        AtomicInteger id = new AtomicInteger();
                        p = new ThreadPoolExecutor(n, n, 20, TimeUnit.SECONDS, QUEUE, r -> {
                            Thread t = new Thread(r, "Antimatter rings " + id.incrementAndGet());
                            t.setDaemon(true);
                            t.setPriority(Thread.NORM_PRIORITY - 1); // not the priority of whoever asks first
                            return t;
                        });
                        p.allowCoreThreadTimeOut(true);
                        pool = p;
                    }
                }
            }
            return p;
        } catch (Throwable t) {
            Guard.fail(Feature.JOIN_RINGS, t);
            return vanilla;
        }
    }

    /** A caller about to wait for ring positions runs the searches nobody has started yet, then waits. */
    public static <T> T join(java.util.concurrent.CompletableFuture<T> future) {
        if (!future.isDone()) {
            boost();
        }
        while (!future.isDone()) {
            Runnable r = QUEUE.poll();
            if (r == null) {
                break;
            }
            r.run();
        }
        return future.join();
    }

    /** Someone needs the positions now: the pool grows to the shared pool's size for what is left. */
    private static void boost() {
        ThreadPoolExecutor p = pool;
        int full = Math.max(1, Machine.THREADS - 2);
        if (p != null && p.getMaximumPoolSize() < full) {
            synchronized (StrongholdRings.class) {
                if (p.getMaximumPoolSize() < full) {
                    p.setMaximumPoolSize(full);
                    p.setCorePoolSize(full); // starts threads for the queued searches
                }
            }
        }
    }
}
