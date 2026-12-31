package ee.vance.antimatter.memory;

import net.minecraft.ReportedException;
import net.minecraft.util.ThreadingDetector;
import net.minecraft.util.ZeroBitStorage;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.locks.LockSupport;

/**
 * What a block container needs when two threads write to it at once, which never happens in a sound game. The container
 * itself only keeps one number (0 free, 1 somebody writes, 2 somebody writes and another thread came in between); both
 * threads get the game's own report with both of their stacks, as before.
 */
public final class WriterCheck {
    /** The object every container still points to. It does nothing: whoever asks it directly is not stopped by another container. */
    public static final ThreadingDetector NONE = new ThreadingDetector("PalettedContainer") {
        @Override
        public void checkAndLock() {
        }

        @Override
        public void checkAndUnlock() {
        }
    };
    /** Containers with one block only need no room for the others: one object says so for all of them. */
    private static final ZeroBitStorage BLOCKS = new ZeroBitStorage(4096), BIOMES = new ZeroBitStorage(64);

    private static final class Clash {
        final Thread second = Thread.currentThread();
        volatile ReportedException report;
    }

    private static final Map<Object, Clash> CLASHES = new IdentityHashMap<>();

    private WriterCheck() {
    }

    public static ZeroBitStorage empty(int size) {
        return size == 4096 ? BLOCKS : size == 64 ? BIOMES : new ZeroBitStorage(size);
    }

    /** Before the container is marked with 2: this thread is the one that came in between. */
    public static void noted(Object container) {
        synchronized (CLASHES) {
            CLASHES.putIfAbsent(container, new Clash());
        }
    }

    public static void forget(Object container) {
        synchronized (CLASHES) {
            CLASHES.remove(container);
        }
    }

    private static Clash of(Object container) {
        synchronized (CLASHES) {
            return CLASHES.computeIfAbsent(container, c -> new Clash()); // there unless a third thread was in it too
        }
    }

    /** The second thread: waits for the report of the first and ends with it. */
    public static void fail(Object container) {
        Clash c = of(container);
        while (c.report == null) LockSupport.parkNanos(100_000L);
        throw c.report;
    }

    /** The first thread, when it is done: makes the report. */
    public static void report(Object container) {
        Clash c = of(container);
        throw c.report = ThreadingDetector.makeThreadingException("PalettedContainer", c.second);
    }
}
