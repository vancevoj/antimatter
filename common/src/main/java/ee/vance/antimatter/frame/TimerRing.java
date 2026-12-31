package ee.vance.antimatter.frame;

import ee.vance.antimatter.gpu.TimerPool;

import java.util.function.IntConsumer;

/** Render-thread timestamp pairs. Each slot owns its start and end queries until the pair is collected. */
final class TimerRing {
    private final TimerPool pool;
    private final IntConsumer write;
    private final IntConsumer collect;
    private final boolean delayed;
    private final boolean[] pending;
    private int next;
    private boolean open;
    private boolean nextPairReady;

    TimerRing(TimerPool pool, IntConsumer write, IntConsumer collect, boolean delayed) {
        this.pool = pool;
        this.write = write;
        this.collect = collect;
        this.delayed = delayed;
        pending = new boolean[pool.size() / 2];
    }

    /** Return the new sample's slot, or -1 to leave an unfinished pair and its CPU timestamps untouched. */
    int begin() {
        if (pending[next]) {
            if (delayed && !ready()) {
                return -1;
            }
            collect.accept(next);
            pending[next] = false;
        }
        write.accept(2 * next);
        open = true;
        return next;
    }

    /** Check two old samples together. Reuse the proof for the second pair only until its next write. */
    private boolean ready() {
        if (nextPairReady) {
            nextPairReady = false;
            return true;
        }
        if (next + 1 < pending.length && pending[next + 1] && pool.availableRange(2 * next, 4)) {
            nextPairReady = true;
            return true;
        }
        return pool.availableRange(2 * next, 2);
    }

    void submit() {
        if (!open) {
            return;
        }
        open = false;
        write.accept(2 * next + 1);
        pending[next] = true;
        next = (next + 1) % pending.length;
        if (delayed) {
            return; // no driver questions in the command stream just before the swap
        }
        // Original probe schedule when the experiment is off.
        for (int i = 1; i < pending.length; i++) {
            int old = (next + i) % pending.length;
            if (!pending[old] || !pool.available(2 * old + 1)) {
                break;
            }
            collect.accept(old);
            pending[old] = false;
        }
    }
}
