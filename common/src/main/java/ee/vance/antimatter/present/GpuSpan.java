package ee.vance.antimatter.present;

import ee.vance.antimatter.gpu.CommandEncoder;
import ee.vance.antimatter.gpu.Gpu;
import ee.vance.antimatter.gpu.GpuDevice;
import ee.vance.antimatter.gpu.TimerPool;

/**
 * GPU time of one span of commands (timestamp queries, read a few frames later without stalling). Used to measure
 * what a piece of work costs on this GPU, for example the vanilla full-screen blit that direct present skips.
 * Through the GPU layer: one timer pool, begin = 2k, end = 2k + 1.
 */
public final class GpuSpan {
    private static final int RING = 4;
    private final boolean[] issued = new boolean[RING];
    private TimerPool pool;
    private CommandEncoder encoder;
    private int slot;
    private boolean init;
    private boolean supported;
    private double ema;
    private long samples;

    public void begin() {
        if (!init) {
            init = true;
            GpuDevice d = Gpu.device();
            supported = d.caps().timestamps;
            if (supported) {
                pool = d.createTimerPool(2 * RING);
                encoder = d.encoder();
            }
        }
        if (!supported) {
            return;
        }
        int s = slot % RING;
        if (issued[s]) {
            if (!pool.available(2 * s + 1)) {
                return; // still in flight: skip this sample rather than wait
            }
            collect(s);
        }
        encoder.writeTimestamp(pool, 2 * s);
    }

    public void end() {
        if (!supported) {
            return;
        }
        int s = slot % RING;
        if (issued[s]) {
            return; // begin skipped this slot
        }
        encoder.writeTimestamp(pool, 2 * s + 1);
        issued[s] = true;
        slot++;
    }

    private void collect(int s) {
        long b = pool.valueNs(2 * s);
        long e = pool.valueNs(2 * s + 1);
        issued[s] = false;
        double ns = e - b;
        if (ns >= 0 && ns < 1e9) {
            ema = samples == 0 ? ns : ema + 0.05 * (ns - ema);
            samples++;
        }
    }

    public double avgNs() {
        return ema;
    }

    public long samples() {
        return samples;
    }

    public boolean supported() {
        return supported;
    }
}
