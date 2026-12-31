package ee.vance.antimatter.terrain;

/**
 * Render-thread FIFO of ranges the GPU is still reading. Both copies and draws
 * use the same GL context. A signalled draw fence proves completion of every
 * copy submitted before that fence, even when an earlier slot was skipped.
 */
final class UploadCompletion {
    interface Driver {
        long fence();
        boolean done(long fence);
        void delete(long fence);
        void release(int offset, int bytes);
    }

    private final Driver driver;
    // Each pair occupies one long. Keep sequence numbers across world changes
    // so a late notification from a previous mapping cannot retire new copies.
    private long[] ranges = new long[256];
    private long head, tail, covered, complete;
    private long fallback, fallbackEnd;
    private int withoutProgress;
    long shared, dedicated;

    UploadCompletion(Driver driver) {
        this.driver = driver;
    }

    void add(int offset, int bytes) {
        int mask = ranges.length - 1;
        if (tail - head == ranges.length) {
            long[] larger = new long[ranges.length * 2];
            for (long i = head; i < tail; i++) {
                larger[(int) i & (larger.length - 1)] = ranges[(int) i & mask];
            }
            ranges = larger;
        }
        ranges[(int) tail & (ranges.length - 1)] = ((long) offset << 32) | (bytes & 0xffffffffL);
        tail++;
    }

    /** Called only after inserting a real draw fence. The command ring owns it. */
    long submitted() {
        if (covered == tail) return 0;
        covered = tail;
        shared++;
        return tail;
    }

    void signalled(long end) {
        if (end > complete && end <= tail) complete = end;
    }

    void frame() {
        if (fallback != 0 && (complete >= fallbackEnd || driver.done(fallback))) {
            signalled(fallbackEnd);
            driver.delete(fallback);
            fallback = 0;
        }
        if (head < complete) {
            withoutProgress = 0;
            do {
                long pair = ranges[(int) head & (ranges.length - 1)];
                driver.release((int) (pair >>> 32), (int) pair);
                head++;
            } while (head < complete);
        }
        if (head == tail || fallback != 0) return;
        // Some layers upload after the last draw. A stationary view can also
        // stop rotating command slots. Age requests a fence, never a release.
        if (covered < tail || ++withoutProgress >= 8) {
            fallback = driver.fence();
            if (fallback == 0) return;
            fallbackEnd = covered = tail;
            withoutProgress = 0;
            dedicated++;
        }
    }

    /** The caller has waited for all GPU work and is discarding this mapping. */
    void reset() {
        if (fallback != 0) driver.delete(fallback);
        fallback = 0;
        head = complete = covered = tail;
        withoutProgress = 0;
        if (ranges.length > 4096) ranges = new long[256];
    }
}
