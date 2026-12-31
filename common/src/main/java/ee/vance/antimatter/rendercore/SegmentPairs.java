package ee.vance.antimatter.rendercore;

import ee.vance.antimatter.gpu.GpuException;
import ee.vance.antimatter.gpu.GpuFence;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Consecutive arena segments share one completion fence. Signal after the second segment's last draw and check
 * before reusing the first. Only draws that acquire a segment advance the ring, even across empty frames.
 */
final class SegmentPairs {
    private final GpuFence[] fences;
    private final Consumer<GpuFence> signal;
    private boolean skipFrame;
    private boolean retry;
    long busyFrames;

    SegmentPairs(int segments, Supplier<GpuFence> create, Consumer<GpuFence> signal) {
        if (segments < 4 || (segments & 1) != 0) {
            throw new IllegalArgumentException("Need at least two whole pairs of arena segments");
        }
        this.signal = signal;
        fences = new GpuFence[segments / 2];
        for (int i = 0; i < fences.length; i++) {
            fences[i] = create.get();
        }
    }

    boolean acquire(int segment) {
        if (skipFrame) {
            return false;
        }
        if ((segment & 1) != 0) {
            return true; // acquired both on the preceding turn
        }
        GpuFence fence = fences[segment / 2];
        if (!fence.armed()) {
            return true; // first trip through the ring
        }
        // Normally two swaps have already followed the pair. If a swap was skipped, the first retry can flush.
        boolean ready = retry ? fence.poll() : fence.pollSubmitted();
        if (fence.failed()) {
            throw new GpuException("Could not verify render core segment completion");
        }
        retry = !ready;
        if (!ready) {
            skipFrame = true;
            busyFrames++;
            return false;
        }
        fence.reset();
        return true;
    }

    /** A negative segment means no arena draws. A busy pair remains armed for the next frame to retry. */
    void endFrame(int segment) {
        skipFrame = false;
        if (segment >= 0 && (segment & 1) != 0) {
            GpuFence fence = fences[segment / 2];
            signal.accept(fence);
            if (!fence.armed()) {
                throw new GpuException("Could not arm render core segment fence");
            }
        }
    }
}
