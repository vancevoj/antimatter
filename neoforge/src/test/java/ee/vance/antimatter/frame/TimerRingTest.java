package ee.vance.antimatter.frame;

import ee.vance.antimatter.gpu.TimerPool;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TimerRingTest {
    private static final class Pool implements TimerPool {
        private final boolean[] ready = new boolean[12];
        private final boolean[] pending = new boolean[12];
        private final List<Integer> read = new ArrayList<>();
        int writes, checks;

        @Override public int size() { return ready.length; }
        @Override public boolean available(int index) {
            assertTrue(pending[index]);
            checks++;
            return ready[index];
        }
        @Override public long valueNs(int index) {
            assertTrue(pending[index] && ready[index], "would block on an unfinished timestamp");
            pending[index] = false;
            return index;
        }
        @Override public void close() {}

        void write(int index) {
            assertFalse(pending[index], "would overwrite an unfinished timestamp");
            pending[index] = true;
            ready[index] = false;
            writes++;
        }

        void collect(int slot) {
            valueNs(2 * slot);
            valueNs(2 * slot + 1);
            read.add(slot);
        }
    }

    @Test
    void twoOldPairsShareOneReadinessCheckWithoutReadingEitherTwice() {
        Pool pool = new Pool();
        TimerRing ring = new TimerRing(pool, pool::write, pool::collect, true);
        for (int i = 0; i < 6; i++) {
            ring.begin();
            ring.submit();
        }
        java.util.Arrays.fill(pool.ready, true);
        assertEquals(0, ring.begin());
        ring.submit();
        int checks = pool.checks;
        assertEquals(1, ring.begin());
        ring.submit();
        assertEquals(checks, pool.checks);
        assertEquals(List.of(0, 1), pool.read);
        for (int i = 2; i < 6; i++) {
            assertEquals(i, ring.begin());
            ring.submit();
        }
        assertEquals(-1, ring.begin(), "old proof cannot survive a rewrite");
        ring.submit();
    }

    @Test
    void pendingPairSurvivesMissingStartOrEndAndNoSubmissionPolls() {
        Pool pool = new Pool();
        TimerRing ring = new TimerRing(pool, pool::write, pool::collect, true);
        for (int i = 0; i < 6; i++) {
            assertEquals(i, ring.begin());
            ring.submit();
        }
        assertEquals(0, pool.checks);
        assertEquals(-1, ring.begin());
        ring.submit();
        pool.ready[1] = true;
        assertEquals(-1, ring.begin());
        ring.submit();
        assertEquals(12, pool.writes);
        assertTrue(pool.read.isEmpty());
        for (int i = 0; i < 30; i++) {
            int slot = i % 6;
            pool.ready[2 * slot] = pool.ready[2 * slot + 1] = true;
            assertEquals(slot, ring.begin());
            assertEquals(slot, pool.read.get(i));
            int before = pool.checks;
            ring.submit();
            assertEquals(before, pool.checks);
        }
        assertEquals(72, pool.writes);
    }

    @Test
    void originalScheduleStillCollectsAvailableSamplesAtSubmit() {
        Pool pool = new Pool();
        TimerRing ring = new TimerRing(pool, pool::write, pool::collect, false);
        for (int i = 0; i < 5; i++) {
            assertEquals(i, ring.begin());
            ring.submit();
            pool.ready[2 * i] = pool.ready[2 * i + 1] = true;
        }
        assertEquals(List.of(0, 1, 2, 3), pool.read);
    }
}
