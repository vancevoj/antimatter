package ee.vance.antimatter.modern;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.IntConsumer;

/**
 * A few cores that help the game thread with one large piece of a client tick and sleep the rest of the time. The game
 * thread always works along and comes back when everything is done, so nobody else sees that others took part.
 */
public final class Team {
    private static final int SIZE = Math.clamp(Runtime.getRuntime().availableProcessors() / 4, 1, 3);

    private static final class Job {
        final IntConsumer body;
        final int parts;
        final AtomicInteger next = new AtomicInteger(), done = new AtomicInteger();
        final Thread owner = Thread.currentThread();
        volatile Throwable failed;
        volatile boolean waits;

        Job(IntConsumer body, int parts) {
            this.body = body;
            this.parts = parts;
        }

        void work() {
            for (int i; (i = next.getAndIncrement()) < parts; ) {
                try {
                    if (failed == null) body.accept(i);
                } catch (Throwable t) {
                    failed = t;
                } finally {
                    if (done.incrementAndGet() == parts && waits) LockSupport.unpark(owner);
                }
            }
        }

        /** The pieces others have begun: a short look, then sleep until the last one wakes us (a helper may have lost its core). */
        void await() {
            if (done.get() >= parts) return;
            long until = System.nanoTime() + 20_000L;
            while (done.get() < parts) {
                if (System.nanoTime() < until) {
                    Thread.onSpinWait();
                    continue;
                }
                waits = true;
                if (done.get() < parts) LockSupport.parkNanos(this, 1_000_000L);
            }
        }
    }

    /** One of the helping cores. What the game keeps once for its own thread is kept here for each of them. */
    public static final class Helper extends Thread {
        public final Object[] own = new Object[4];
        volatile boolean parked;

        Helper(int i) {
            super("Antimatter Tick " + i);
            setDaemon(true);
        }

        @Override
        public void run() {
            Job last = null;
            while (true) {
                Job j = job;
                if (j == last || j == null) {
                    parked = true;
                    if (job == j) LockSupport.park(this);
                    parked = false;
                    continue;
                }
                j.work();
                last = j;
            }
        }
    }

    private static volatile Job job;
    private static Helper[] helpers;

    private Team() {
    }

    /** Whether there is anybody to help (a processor with two cores has none to spare). */
    public static boolean there() {
        return Runtime.getRuntime().availableProcessors() >= 4;
    }

    /** Runs {@code body} for 0 to parts - 1, on several cores at once. From the game thread. */
    public static void run(int parts, IntConsumer body) {
        if (helpers == null) {
            helpers = new Helper[SIZE];
            for (int i = 0; i < SIZE; i++) {
                helpers[i] = new Helper(i + 1);
                helpers[i].start();
            }
        }
        Job j = new Job(body, parts);
        job = j;
        for (int i = 0; i < Math.min(SIZE, parts - 1); i++) if (helpers[i].parked) LockSupport.unpark(helpers[i]);
        j.work();
        j.await();
        Throwable t = j.failed;
        if (t instanceof RuntimeException e) throw e;
        if (t instanceof Error e) throw e;
        if (t != null) throw new RuntimeException(t);
    }
}
