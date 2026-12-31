package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class UploadCompletionTest implements UploadCompletion.Driver {
    private long live;
    private boolean done;
    private final List<Integer> released = new ArrayList<>();
    private final UploadCompletion queue = new UploadCompletion(this);

    @Override public long fence() { assertEquals(0, live); return live = 1; }
    @Override public boolean done(long id) { assertEquals(live, id); return done; }
    @Override public void delete(long id) { assertEquals(1, id); assertEquals(live, id); live = 0; }
    @Override public void release(int offset, int bytes) {
        assertEquals(offset + 7, bytes);
        released.add(offset);
    }

    @Test void laterFenceCoversEarlierCopiesButNeverNewerOnes() {
        queue.add(1, 8);
        long first = queue.submitted();
        assertEquals(0, queue.submitted());
        queue.add(2, 9);
        long second = queue.submitted();
        queue.add(3, 10);
        long third = queue.submitted();
        queue.signalled(second);
        queue.frame();
        assertEquals(List.of(1, 2), released);
        queue.signalled(first);
        queue.frame();
        assertEquals(2, released.size());
        queue.signalled(third);
        queue.frame();
        assertEquals(List.of(1, 2, 3), released);
        assertEquals(0, queue.dedicated);
    }

    @Test void noCommandPathProtectsEachCopyUntilComplete() {
        queue.add(1, 8);
        queue.frame();
        queue.add(2, 9);
        for (int i = 0; i < 100; i++) queue.frame();
        assertTrue(released.isEmpty());
        assertEquals(1, queue.dedicated);
        done = true;
        queue.frame();
        assertEquals(List.of(1), released);
        assertEquals(2, queue.dedicated);
        queue.frame();
        assertEquals(List.of(1, 2), released);
        assertEquals(0, live);
    }

    @Test void stoppedCommandRingGetsABackstopAndLateNotificationIsHarmless() {
        queue.add(1, 8);
        long old = queue.submitted();
        for (int i = 0; i < 20; i++) queue.frame();
        assertEquals(1, live);
        assertTrue(released.isEmpty());
        done = true;
        queue.frame();
        assertEquals(List.of(1), released);
        queue.add(2, 9);
        queue.submitted();
        queue.signalled(old);
        queue.frame();
        assertEquals(List.of(1), released);
    }

    @Test void resetWithOutstandingWorkDoesNotFreeNewMapping() {
        queue.add(1, 8);
        long old = queue.submitted();
        queue.add(2, 9);
        queue.frame();
        assertEquals(1, live);
        queue.reset();
        assertEquals(0, live);
        queue.add(0, 7);
        long latest = queue.submitted();
        queue.signalled(old);
        queue.frame();
        assertTrue(released.isEmpty());
        queue.signalled(latest);
        queue.frame();
        assertEquals(List.of(0), released);
    }

    @Test void wrappedStorageGrowsDuringDelayedCompletion() {
        for (int i = 0; i < 235; i++) queue.add(i, i + 7);
        queue.signalled(queue.submitted());
        queue.frame();
        for (int i = 235; i < 18200; i++) queue.add(i, i + 7);
        queue.signalled(queue.submitted());
        queue.frame();
        assertEquals(18200, released.size());
        for (int i = 0; i < released.size(); i++) assertEquals(i, released.get(i).intValue());
    }

    @Test void sharedCompletionCanRetireAnOlderFallback() {
        queue.add(10, 17);
        queue.frame();
        assertEquals(1, live);
        queue.add(11, 18);
        queue.signalled(queue.submitted());
        queue.frame();
        assertEquals(0, live);
        assertEquals(List.of(10, 11), released);
    }

    @Test void missingFenceNeverApprovesAnUpload() {
        var unprotected = new UploadCompletion(new UploadCompletion.Driver() {
            public long fence() { return 0; }
            public boolean done(long fence) { throw new AssertionError(); }
            public void delete(long fence) { throw new AssertionError(); }
            public void release(int offset, int bytes) { throw new AssertionError(); }
        });
        unprotected.add(1, 8);
        for (int i = 0; i < 20; i++) unprotected.frame();
        unprotected.reset();
    }
}
