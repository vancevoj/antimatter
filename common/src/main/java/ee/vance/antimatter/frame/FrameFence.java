package ee.vance.antimatter.frame;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.gpu.Gpu;
import ee.vance.antimatter.gpu.GpuFence;

import java.util.function.BooleanSupplier;

/**
 * Caps how many frames the GPU may queue, and when the GPU is the bottleneck, starts each frame just in time.
 *
 * <p>Queue cap: drivers let the CPU run up to three frames ahead when the GPU is the bottleneck, which adds two
 * frames of input latency, and some drivers spin a CPU core inside the swap while they wait. A fence after each swap
 * and a sleeping poll at the next frame's start bound the queue on every vendor (GL 3.2 core sync objects, macOS
 * included) and give the waiting time back to the OS.
 *
 * <p>Anti-lag (the Reflex idea, done with plain GL): once the previous frame's fence signals, the GPU is starting on
 * the frame just submitted and will be busy for about one GPU frame time G. The next frame's CPU work takes about C.
 * Starting it right away means its input waits in the queue for G - C. So sleep G - C - margin first, then sample
 * input. The margin is steered by measured GPU idle gaps (GPU timestamps): if the GPU ever starves, the margin grows;
 * if it never does, the margin shrinks slowly. Throughput stays the same, latency drops by up to G - C per frame.
 * Only active while the fence actually makes the CPU wait (GPU-bound).
 *
 * <p>Through the GPU layer: a ring of four reusable fences, re-armed after each swap (GL: the same glFenceSync,
 * glClientWaitSync and glDeleteSync calls as before). On 26.x the fence is armed before the frame's submit and
 * signals when that submission completes.
 */
public final class FrameFence {
    private static final GpuFence[] RING = new GpuFence[4];
    /** The fence being waited on, for the allocation-free poll below. */
    private static GpuFence waiting;
    private static final BooleanSupplier SIGNALED = () -> {
        ee.vance.antimatter.fg.FrameGen.lookInput(System.nanoTime()); // (frame generation's present thread only)
        return waiting.poll();
    };
    private static int head;
    private static long waitedNs;
    private static long waits;

    // Anti-lag state.
    private static double bound;           // EMA of "the CPU had to wait for the GPU this frame"
    private static double marginNs = 1_500_000.0;
    private static double lastDelayNs;
    private static double emaDelayNs;
    private static long seenGpuFrames;
    private static double gapFloor = Double.MAX_VALUE;
    private static int gapFloorAge;

    private FrameFence() {
    }

    /** After the swap of frame k. */
    public static void afterSwap() {
        if (!Feature.FRAME_FENCE.on() || Config.framesInFlight == 0) {
            return;
        }
        try {
            int slot = head & 3;
            GpuFence f = RING[slot];
            if (f == null) {
                f = RING[slot] = Gpu.device().createFence();
            }
            Gpu.device().encoder().signal(f);
            head++;
        } catch (Throwable t) {
            Guard.fail(Feature.FRAME_FENCE, t);
        }
    }

    /** At the start of frame k+1: wait until at most framesInFlight - 1 frames are still queued. */
    public static void beforeFrame() {
        if (!Feature.FRAME_FENCE.on() || Config.framesInFlight == 0 || head == 0) {
            return;
        }
        try {
            int n = Config.framesInFlight;
            int idx = head - n;
            if (idx < 0) {
                return;
            }
            int slot = idx & 3;
            GpuFence fence = RING[slot];
            if (fence == null || !fence.armed()) {
                return;
            }
            long t0 = System.nanoTime();
            boolean waited = false;
            if (!fence.poll()) {
                // 100 ms safety: a broken driver must never hang the game.
                waiting = fence;
                Waiter.poll(SIGNALED, 100_000_000L, 100_000L);
                waiting = null;
                long w = System.nanoTime() - t0;
                waits++;
                waitedNs += w;
                waited = w > 200_000L;
            }
            fence.reset();
            antiLag(waited, n);
        } catch (Throwable t) {
            Guard.fail(Feature.FRAME_FENCE, t);
        }
    }

    private static void antiLag(boolean waited, int framesInFlight) {
        // GPU-bound: the CPU had to wait for the GPU, or we already delayed last frame because of it and the GPU still
        // takes longer than the CPU (once anti-lag works, the wait itself mostly disappears).
        boolean signal = waited || (lastDelayNs > 0 && GpuTimer.gpuTime() > FrameTimeline.cpuTime());
        bound += 0.05 * ((signal ? 1.0 : 0.0) - bound);
        lastDelayNs = 0;
        if (!Feature.ANTI_LAG.on() || !GpuTimer.supported() || framesInFlight < 2 || Metronome.wokeOnGrid()) {
            emaDelayNs += 0.05 * (0 - emaDelayNs);
            return;
        }
        if (bound < 0.5) {
            emaDelayNs += 0.05 * (0 - emaDelayNs);
            return;
        }
        steerMargin();
        double g = GpuTimer.gpuTime();
        double c = FrameTimeline.cpuTime();
        double delay = Math.min(g - c - marginNs, 0.8 * g);
        if (delay > 100_000.0) {
            Waiter.until(System.nanoTime() + (long) delay, null);
            lastDelayNs = delay;
        }
        emaDelayNs += 0.05 * (lastDelayNs - emaDelayNs);
    }

    /** GPU idle gaps above the floor (the swap's own GPU work) mean we started too late: widen the margin. */
    private static void steerMargin() {
        long seen = GpuTimer.collected();
        if (seen == seenGpuFrames) {
            return;
        }
        seenGpuFrames = seen;
        double gap = GpuTimer.lastIdleGap();
        if (gap < gapFloor || ++gapFloorAge > 600) {
            gapFloor = gap;
            gapFloorAge = 0;
        }
        double excess = gap - gapFloor;
        if (excess > 250_000.0) {
            marginNs = Math.min(8_000_000.0, marginNs + 250_000.0);
        } else {
            marginNs = Math.max(300_000.0, marginNs - 10_000.0);
        }
    }

    public static long waits() {
        return waits;
    }

    public static double avgWaitMs() {
        return waits == 0 ? 0 : waitedNs / 1e6 / waits;
    }

    public static double antiLagDelayMs() {
        return emaDelayNs / 1e6;
    }

    public static double antiLagMarginMs() {
        return marginNs / 1e6;
    }

    public static boolean gpuBound() {
        return bound > 0.5;
    }
}
