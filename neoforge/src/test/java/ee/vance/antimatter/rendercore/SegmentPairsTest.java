package ee.vance.antimatter.rendercore;

import ee.vance.antimatter.gpu.GpuException;
import ee.vance.antimatter.gpu.GpuFence;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SegmentPairsTest {
    private static final class Fence implements GpuFence {
        boolean armed, done, failed;
        int signals, checks, retries;

        void signal() {
            assertFalse(armed, "never replace a live fence");
            armed = true;
            done = false;
            signals++;
        }

        @Override public boolean armed() { return armed; }
        @Override public boolean pollSubmitted() { checks++; return done || failed; }
        @Override public boolean poll() { retries++; return done || failed; }
        @Override public boolean failed() { return failed; }
        @Override public boolean await(long timeoutNs) { throw new AssertionError("unexpected wait"); }
        @Override public void reset() {
            assertTrue(done && !failed, "never release a pair without proof");
            armed = false;
        }
        @Override public void close() { reset(); }
    }

    private final List<Fence> fences = new ArrayList<>();
    private final SegmentPairs pairs = new SegmentPairs(4, () -> {
        Fence f = new Fence();
        fences.add(f);
        return f;
    }, f -> ((Fence) f).signal());

    private void draw(int segment) {
        assertTrue(pairs.acquire(segment));
        pairs.endFrame(segment);
    }

    @Test
    void oneFenceAndOneCheckPerPairEvenAcrossEmptyFrames() {
        assertEquals(2, fences.size());
        for (int turn = 0; turn < 24; turn++) {
            Fence current = fences.get(turn % 2);
            current.done = true;
            draw(2 * (turn % 2));
            pairs.endFrame(-1);
            assertFalse(current.armed);
            draw(2 * (turn % 2) + 1);
            assertTrue(current.armed);
        }
        for (Fence fence : fences) {
            assertEquals(12, fence.signals);
            assertEquals(11, fence.checks);
            assertEquals(0, fence.retries);
        }
        assertEquals(0, pairs.busyFrames);
    }

    @Test
    void aBusyPairDefersOnceForAllDrawsAndResumesAtTheSameSegment() {
        for (int i = 0; i < 4; i++) draw(i);
        Fence first = fences.get(0);
        assertFalse(pairs.acquire(0));
        first.done = true;
        for (int i = 0; i < 500; i++) assertFalse(pairs.acquire(0));
        assertTrue(first.armed);
        assertEquals(1, first.checks);
        assertEquals(0, first.retries);
        assertEquals(1, pairs.busyFrames);
        pairs.endFrame(-1);
        draw(0);
        assertEquals(1, first.retries);
        assertFalse(first.armed);
        draw(1);
        assertEquals(2, first.signals);
        assertFalse(pairs.acquire(2));
        assertEquals(1, fences.get(1).checks);
    }

    @Test
    void failedWaitAndMissingSignalCannotAuthorizeAWrite() {
        for (int i = 0; i < 4; i++) draw(i);
        fences.get(0).failed = true;
        assertThrows(GpuException.class, () -> pairs.acquire(0));
        assertTrue(fences.get(0).armed);
        SegmentPairs broken = new SegmentPairs(4, Fence::new, f -> {});
        assertThrows(GpuException.class, () -> broken.endFrame(1));
    }
}
