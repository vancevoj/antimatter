package ee.vance.antimatter.early;

import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Antimatter's work at JVM exit, bounded. One shutdown hook carries all of it: each task runs on its own daemon thread and
 * the hook returns after {@link #BUDGET_MS} whatever is still running (the JVM then ends those threads with the process).
 * A quit therefore never waits on Antimatter for longer than that, even when a task is slow (a big file, a slow disk) or
 * blocked on a lock some other thread holds forever. Tasks only write their own files, through a temporary file and a
 * rename where a cut write would matter, and never wait on a game thread.
 */
public final class AtExit {
    /** Two seconds: every task writes a few KB to a few MB; a healthy disk does that in milliseconds. */
    static final long BUDGET_MS = 2000;
    private static final List<Task> TASKS = new CopyOnWriteArrayList<>();
    private static boolean hooked;

    record Task(String name, Runnable work) {
    }

    private AtExit() {
    }

    /** Runs {@code work} when the JVM exits, within the shared budget. Too late once the JVM is exiting: then it is dropped. */
    public static synchronized void add(String name, Runnable work) {
        if (!hooked) {
            try {
                Runtime.getRuntime().addShutdownHook(new Thread(() -> run(TASKS, BUDGET_MS), "Antimatter at exit"));
                hooked = true;
            } catch (IllegalStateException exiting) {
                return;
            }
        }
        TASKS.add(new Task(name, work));
    }

    /** Starts every task and waits for them until {@code budgetMs} is spent. Returns the names of those still running. */
    static List<String> run(List<Task> tasks, long budgetMs) {
        long end = System.nanoTime() + budgetMs * 1_000_000L;
        List<Thread> threads = new ArrayList<>();
        for (Task t : tasks) {
            Thread th = new Thread(() -> {
                try {
                    t.work().run();
                } catch (Throwable ignored) {
                    // the next launch starts without this file, as after a crash
                }
            }, "Antimatter at exit: " + t.name());
            th.setDaemon(true);
            th.start();
            threads.add(th);
        }
        List<String> late = new ArrayList<>();
        for (Thread th : threads) {
            long left = (end - System.nanoTime()) / 1_000_000L;
            try {
                if (left > 0) {
                    th.join(left);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (th.isAlive()) {
                late.add(th.getName());
            }
        }
        if (!late.isEmpty()) {
            LoggerFactory.getLogger("Antimatter").warn("Left unfinished at exit after {} ms: {}", budgetMs, late);
        }
        return late;
    }
}
