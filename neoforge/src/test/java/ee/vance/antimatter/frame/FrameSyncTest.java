package ee.vance.antimatter.frame;

import ee.vance.antimatter.gpu.GpuFence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** frame.sync: tokens complete only after the fence armed after their frame's swap, in order, with a drain fallback. */
class FrameSyncTest {
    /** A fence the test signals by hand. */
    static class Fake implements GpuFence {
        boolean armed;
        boolean signaled;
        boolean fail;

        public boolean armed() { return armed; }
        public boolean poll() { return !armed || signaled || fail; }
        public boolean await(long timeoutNs) { return poll(); }
        public boolean failed() { return fail; }
        public void reset() { armed = false; signaled = false; }
        public void close() { reset(); }
    }

    private final List<Fake> made = new ArrayList<>();
    private final List<Fake> order = new ArrayList<>();
    private long now = 1_000_000_000L;
    private int finishes;
    private boolean on = true;
    private int failures;

    @BeforeEach
    void setUp() {
        FrameSync.resetForTest();
        FrameSync.create = () -> {
            Fake f = new Fake();
            made.add(f);
            return f;
        };
        FrameSync.signal = f -> {
            ((Fake) f).armed = true;
            ((Fake) f).signaled = false;
            order.add((Fake) f);
        };
        FrameSync.finish = () -> finishes++;
        FrameSync.enabled = () -> on;
        FrameSync.clock = () -> now;
        FrameSync.onFail = t -> failures++;
    }

    @AfterEach
    void tearDown() {
        FrameSync.resetForTest();
    }

    @Test
    void notUsableBeforeTheFirstSwap() {
        assertFalse(FrameSync.usable());
        FrameSync.afterSwap();
        assertTrue(FrameSync.usable());
    }

    @Test
    void aTokenIsDoneOnlyAfterItsFramesFenceSignals() {
        FrameSync.afterSwap(); // frame 1 presented, fence 0 covers it
        long t2 = FrameSync.token(); // recorded in frame 2
        assertEquals(2, t2);
        assertFalse(FrameSync.done(t2));
        FrameSync.afterSwap(); // frame 2 presented, fence 1 covers it
        assertFalse(FrameSync.done(t2));
        order.get(0).signaled = true; // frame 1 done
        now += 1000;
        FrameSync.afterSwap();
        assertTrue(FrameSync.done(1));
        assertFalse(FrameSync.done(t2));
        order.get(1).signaled = true;
        FrameSync.afterSwap();
        assertTrue(FrameSync.done(t2));
        assertFalse(FrameSync.done(FrameSync.token()));
        assertEquals(0, finishes);
    }

    @Test
    void laterFenceCompletesEarlierFramesInOrderOnly() {
        FrameSync.afterSwap();
        FrameSync.afterSwap();
        order.get(1).signaled = true; // a newer fence never completes frames behind a busy older one
        FrameSync.afterSwap();
        assertFalse(FrameSync.done(1));
        order.get(0).signaled = true;
        FrameSync.afterSwap();
        assertTrue(FrameSync.done(2));
    }

    @Test
    void fullRingLetsTheNextFenceCoverMoreFrames() {
        for (int i = 0; i < 40; i++) {
            FrameSync.afterSwap(); // nothing signals: at most 16 fences armed
        }
        assertTrue(made.size() <= 16);
        long token = FrameSync.token();
        for (Fake f : made) {
            f.signaled = true;
        }
        FrameSync.afterSwap(); // collects all, arms a new one for the current frame
        assertFalse(FrameSync.done(token));
        order.get(order.size() - 1).signaled = true;
        FrameSync.afterSwap();
        FrameSync.afterSwap(); // the fence of the token's frame is checked once it is no longer the newest
        assertTrue(FrameSync.done(token));
    }

    @Test
    void staleSwapsOrSwitchOffDrainOnceAndCompleteEverything() {
        FrameSync.afterSwap();
        long token = FrameSync.token();
        now += 2_000_000_000L; // no swap for two seconds
        assertFalse(FrameSync.usable());
        assertEquals(1, finishes);
        assertTrue(FrameSync.done(token));
        FrameSync.afterSwap();
        assertTrue(FrameSync.usable());
        long next = FrameSync.token();
        assertFalse(FrameSync.done(next));
        on = false;
        assertFalse(FrameSync.usable());
        assertTrue(FrameSync.done(next));
        assertEquals(2, finishes);
    }

    @Test
    void aFailedFenceTurnsItOffSafely() {
        FrameSync.afterSwap();
        long token = FrameSync.token();
        order.get(0).fail = true;
        FrameSync.afterSwap();
        FrameSync.afterSwap(); // checked once a newer fence exists
        assertEquals(1, failures);
        assertFalse(FrameSync.usable());
        assertTrue(FrameSync.done(token));
    }

    @Test
    void theFenceOfTheFrameJustPresentedIsNeverChecked() {
        FrameSync.afterSwap();
        order.get(0).signaled = true;
        FrameSync.afterSwap();
        assertFalse(FrameSync.done(1)); // only one older fence: left for the next frame
        FrameSync.afterSwap();
        assertTrue(FrameSync.done(1));
    }

    @Test
    void expensiveChecksRunEveryOtherFrame() {
        FrameSync.create = () -> {
            Fake f = new Fake() {
                @Override
                public boolean poll() {
                    now += 20_000; // 20 us a check
                    return true;
                }
            };
            made.add(f);
            return f;
        };
        for (int i = 0; i < 400; i++) {
            FrameSync.afterSwap();
        }
        long before = FrameSync.polls;
        for (int i = 0; i < 100; i++) {
            FrameSync.afterSwap();
        }
        assertEquals(50, FrameSync.polls - before);
        assertTrue(FrameSync.done(FrameSync.token() - 4)); // still at most four frames behind
    }

    @Test
    void awaitOfTheCurrentFrameDrains() {
        FrameSync.afterSwap();
        long token = FrameSync.token();
        assertTrue(FrameSync.await(token, 1000));
        assertEquals(1, finishes);
        assertTrue(FrameSync.done(token));
    }
}
