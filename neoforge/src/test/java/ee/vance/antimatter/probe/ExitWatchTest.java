package ee.vance.antimatter.probe;

import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The quit report names the thread that holds what a stuck thread waits for. */
class ExitWatchTest {
    @Test
    void clientTimeoutStartsOnlyAfterDisconnect() {
        long grace = ExitWatch.DESTROY_GRACE_MS * 1_000_000L;
        long disconnectFinished = 20 * grace;
        assertFalse(ExitWatch.closeExpired(0, disconnectFinished));
        assertFalse(ExitWatch.closeExpired(disconnectFinished, disconnectFinished - 1));
        assertFalse(ExitWatch.closeExpired(disconnectFinished, disconnectFinished + grace - 1));
        assertTrue(ExitWatch.closeExpired(disconnectFinished, disconnectFinished + grace));
        assertTrue(ExitWatch.closeExpired(-grace, 1));
    }

    @Test
    void stuckServerDoesNotHoldTheExit() {
        long ms = 1_000_000L;
        long start = 1_000 * ms;
        // a server still saving with its workers alive gets the long bound only
        assertFalse(ExitWatch.serverWaitOver(start, 0, start + (ExitWatch.SERVER_MAX_MS - 1) * ms));
        assertTrue(ExitWatch.serverWaitOver(start, 0, start + ExitWatch.SERVER_MAX_MS * ms));
        // once the worker threads are gone it cannot finish: the short bound from then on
        long gone = start + 2_000 * ms;
        assertFalse(ExitWatch.serverWaitOver(start, gone, gone + (ExitWatch.SERVER_STUCK_MS - 1) * ms));
        assertTrue(ExitWatch.serverWaitOver(start, gone, gone + ExitWatch.SERVER_STUCK_MS * ms));
    }

    @Test
    void notExitingWhileTheJvmRuns() {
        assertFalse(ExitWatch.exiting());
    }

    @Test
    void onlyAnExitFromMinecraftDestroyCounts() {
        StackTraceElement exit = new StackTraceElement("java.lang.System", "exit", "System.java", 1);
        StackTraceElement runtime = new StackTraceElement("java.lang.Runtime", "exit", "Runtime.java", 1);
        StackTraceElement destroy = new StackTraceElement("net.minecraft.client.Minecraft", "destroy", "Minecraft.java", 1);
        StackTraceElement crash = new StackTraceElement("net.minecraft.client.Minecraft", "crash", "Minecraft.java", 1);
        assertTrue(ExitWatch.exitFromDestroy(new StackTraceElement[]{runtime, exit, destroy}));
        assertFalse(ExitWatch.exitFromDestroy(new StackTraceElement[]{runtime, exit, crash}));
        assertFalse(ExitWatch.exitFromDestroy(new StackTraceElement[]{destroy}));
    }

    @Test
    void chainNamesTheLockHolder() throws Exception {
        Object lock = new Object();
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread holder = new Thread(() -> {
            synchronized (lock) {
                held.countDown();
                try {
                    release.await();
                } catch (InterruptedException ignored) {
                }
            }
        }, "test holder");
        Thread waiter = new Thread(() -> {
            synchronized (lock) {
                lock.hashCode();
            }
        }, "test waiter");
        holder.start();
        held.await();
        waiter.start();
        try {
            while (waiter.getState() != Thread.State.BLOCKED) {
                Thread.sleep(5);
            }
            Map<Long, ThreadInfo> byId = new HashMap<>();
            for (ThreadInfo ti : ManagementFactory.getThreadMXBean().dumpAllThreads(true, true)) {
                byId.put(ti.getThreadId(), ti);
            }
            String c = ExitWatch.chain(byId.get(waiter.threadId()), byId);
            assertTrue(c.startsWith("\"test waiter\" BLOCKED"), c);
            assertTrue(c.contains("behind a lock held by \"test holder\" WAITING"), c);

            ExitWatch.Report r = ExitWatch.report(waiter, 10);
            assertTrue(r.summary().contains("has not begun to exit"), r.summary());
            assertTrue(r.text().contains("\"test waiter\" #" + waiter.threadId()), r.text());
            assertTrue(r.text().contains("held by \"test holder\""), r.text());
        } finally {
            release.countDown();
            holder.join();
            waiter.join();
        }
    }
}
