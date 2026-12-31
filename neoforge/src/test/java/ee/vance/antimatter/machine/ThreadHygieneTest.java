package ee.vance.antimatter.machine;

import org.junit.jupiter.api.Test;

import java.util.concurrent.ForkJoinPool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThreadHygieneTest {
    @Test
    void linuxCommNamesAreTruncated() {
        // What /proc/self/task/TID/comm shows for Sodium's "Chunk Render Task Executor #3".
        assertTrue(ThreadHygiene.backgroundComm("Chunk Render Ta"));
        assertTrue(ThreadHygiene.backgroundComm("Worker-Main-12"));
        assertTrue(ThreadHygiene.backgroundComm("IO-Worker-3"));
        assertFalse(ThreadHygiene.backgroundComm("Render thread"));
        assertFalse(ThreadHygiene.backgroundComm("Server thread"));
        assertFalse(ThreadHygiene.background("Chunk Render Ta"));
        assertTrue(ThreadHygiene.background("Chunk Render Task Executor #3"));
    }

    @Test
    void everyLiveThreadIsFoundWithoutItsStack() throws InterruptedException {
        var go = new java.util.concurrent.CountDownLatch(1);
        Thread[] many = new Thread[150];
        ThreadGroup inner = new ThreadGroup("inner");
        for (int i = 0; i < many.length; i++) {
            many[i] = new Thread(i % 2 == 0 ? inner : null, () -> {
                try {
                    go.await();
                } catch (InterruptedException ignored) {
                }
            }, "Worker-Main-" + i);
            many[i].start();
        }
        var found = java.util.Set.of(ThreadHygiene.live());
        go.countDown();
        for (Thread t : many) {
            assertTrue(found.contains(t), t.getName());
            t.join();
        }
    }

    @Test
    void leaveTwoWholeCoresInOneCacheWithoutWideningTheAllowedSet() {
        long[] groups = new long[64], pairs = new long[64];
        for (int c = 0; c < 24; c++) {
            groups[c] = c % 12 < 6 ? 0x03f03f : 0xfc0fc0;
            pairs[c] = 0x001001L << (c % 12);
        }
        assertEquals(0x7c07c0L, ThreadHygiene.workerMask(0x7f07f0L, groups, pairs));
        assertEquals(0xffcffcL, ThreadHygiene.workerMask(0xffffffL, groups, pairs));
        assertEquals(0, ThreadHygiene.workerMask(0x03f03fL, groups, pairs));
        assertEquals(0, ThreadHygiene.workerMask(0x7f07e0L, groups, pairs));
        assertEquals(0, ThreadHygiene.workerMask(0x070070L, groups, pairs));
        groups[4] = 0;
        assertEquals(0, ThreadHygiene.workerMask(0x7f07f0L, groups, pairs));
    }

    @Test
    void workerLimitLeavesSmallerPoolsAloneAndRestoresOnlyItsOwnSetting() {
        var limit = new ThreadHygiene.WorkerLimit();
        int target = 4;
        try (var pool = new ForkJoinPool(13)) {
            limit.enter(pool, target);
            limit.enter(pool, target);
            assertEquals(target, pool.getParallelism());
            limit.leave();
            limit.leave();
            assertEquals(13, pool.getParallelism());
            limit.enter(pool, target);
            pool.setParallelism(2);
            limit.leave();
            assertEquals(2, pool.getParallelism());
            limit.enter(pool, target);
            assertEquals(2, pool.getParallelism());
            limit.leave();
            assertEquals(2, pool.getParallelism());
        }
    }

    @Test
    void theGameThreadIsRaisedInAWorldOnSmallProcessorsOnly() {
        var game = new Thread(() -> { });
        var raise = new ThreadHygiene.GameThread();
        raise.enter(game, 6); // Minecraft does it there
        assertEquals(Thread.NORM_PRIORITY, game.getPriority());
        raise.enter(game, 1); // nobody else would get a turn
        assertEquals(Thread.NORM_PRIORITY, game.getPriority());
        raise.enter(game, 4);
        raise.enter(game, 4);
        assertEquals(Thread.MAX_PRIORITY, game.getPriority());
        raise.leave(); // the next world's server thread takes over the priority of this one
        assertEquals(Thread.NORM_PRIORITY, game.getPriority());
        raise.enter(game, 4);
        game.setPriority(7); // another mod's choice stays
        raise.leave();
        assertEquals(7, game.getPriority());
        raise.enter(game, 4);
        assertEquals(7, game.getPriority());
    }

    @Test
    void shareCacheWithoutBorrowingThePairedCores() {
        long[] groups = new long[64], pairs = new long[64];
        for (int i = 0; i < 14; i++) {
            groups[i] = i < 12 ? 0xfff : 1L << i;
            pairs[i] = i < 4 ? 3L << (i & ~1) : 1L << i;
        }
        assertEquals(0xff0, ThreadHygiene.sharedWorkers(0x3fff, groups, pairs));
        assertEquals(0, ThreadHygiene.sharedWorkers(0x3eff, groups, pairs));
        assertEquals(0, ThreadHygiene.sharedWorkers(0x3ffe, groups, pairs));
        assertEquals(0x3000, ThreadHygiene.compilerPair(0x3fff, 0xff0, groups, pairs));
        assertEquals(0, ThreadHygiene.compilerPair(0x1fff, 0xff0, groups, pairs));
        assertEquals(0, ThreadHygiene.compilerPair(0x3fff, 0, groups, pairs));
        pairs[2] = 4;
        assertEquals(0, ThreadHygiene.sharedWorkers(0x3fff, groups, pairs));
    }
}
