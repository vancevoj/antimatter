package ee.vance.antimatter.boot;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

/**
 * The game's background threads with two queues. What the title needs goes there at once. The rest never has more places on these threads than
 * it is allowed to, and not all of them even when the title is there: what the player does meanwhile (the list of worlds, a world that
 * starts) runs on the same threads and must not stand in line behind thousands of small pieces.
 */
final class Lanes {
    private final ConcurrentLinkedQueue<Runnable> first = new ConcurrentLinkedQueue<>(), rest = new ConcurrentLinkedQueue<>();
    private final Executor threads;
    private final AtomicInteger running = new AtomicInteger();
    private int most, busy;
    private volatile boolean closed;

    /** @param most places for the rest until {@link #open} */
    Lanes(Executor threads, int most) {
        this.threads = threads;
        this.most = Math.max(1, most);
    }

    void first(Runnable r) {
        first.add(r);
        threads.execute(() -> run(first.poll()));   // nothing left: somebody of the rest took it already
    }

    void rest(Runnable r) {
        rest.add(r);
        begin();
    }

    private void begin() {
        synchronized (this) {
            if (busy >= most || rest.isEmpty()) return;
            busy++;
        }
        threads.execute(this::one);
    }

    /** One piece on one place, then the place is asked for anew. */
    private void one() {
        try {
            Runnable r = first.poll();
            run(r != null ? r : rest.poll());
        } finally {
            boolean on;
            synchronized (this) {
                on = !rest.isEmpty() && busy <= most;
                if (!on) busy--;
            }
            if (on) threads.execute(this::one);
        }
    }

    private void run(Runnable r) {
        if (r == null) return;
        running.incrementAndGet();
        try {
            if (!closed) r.run();
        } finally {
            running.decrementAndGet();
        }
    }

    /** The title is there: more places for the rest. */
    void open(int places) {
        synchronized (this) {
            most = Math.max(most, places);
        }
        for (int i = 0; i < places; i++) begin();
    }

    /** Nothing that waits is started any more. */
    void close() {
        closed = true;
        first.clear();
        rest.clear();
    }

    /** After {@link #close}, on the game thread: until the last task that had begun is over (a few milliseconds, never longer than two seconds). */
    void quiet() {
        for (long until = System.nanoTime() + 2_000_000_000L; running.get() > 0 && System.nanoTime() < until; ) LockSupport.parkNanos(200_000);
    }
}
