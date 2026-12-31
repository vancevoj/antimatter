package ee.vance.antimatter.chunks;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.frame.Governor;
import ee.vance.antimatter.terrain.Terrain;

/**
 * Upload complete sections on the render thread, prioritizing player edits and synchronous rebuilds.
 * The region renderer checks the elapsed time between sections and lets old work bypass the limit.
 * Other renderers use the frame slack measured by the {@link Governor} and drain faster when compile
 * buffers run out. Neither path can interrupt a section already being uploaded.
 */
public final class UploadBudget {
    // End a burst at a section boundary. A slow frame or a sustained queue must
    // never hold the workers behind the short budget indefinitely.
    static final long BURST_NS = 320_000;
    static final long CATCH_UP_NS = 5_000_000;
    private static final long MAX_AGE_NS = 1_000_000_000L;

    private static double avgGroupNs = 100_000;
    private static long groups;
    private static long frames;
    private static long deferredFrames;
    private static long worstFrameNs;
    private static long worstBurstNs;

    // Per frame upload time and backlog, asked for by the shader add-on.
    public static final int RING = 8192;
    private static final float[] RING_MS = new float[RING];
    private static final int[] RING_LEFT = new int[RING];
    private static final long[] RING_FRAME = new long[RING];
    private static long ringCount;

    private UploadBudget() {
    }

    // The old ceiling can fill an entire frame on fast systems. Leave at
    // least one complete group per drain and catch up at the same age.
    static long terrainBurst(double interval) {
        if (!(interval > 0)) return BURST_NS;
        return ee.vance.antimatter.plain.Old.clamp((long) (interval * 0.2), 80_000L, BURST_NS);
    }

    /** Called in place of {@code uploadAllPendingUploads()}. Returns false when the caller must run vanilla. */
    public static boolean drain(UploadQueue q, int freeBuffers, long frameIndex) {
        if (!Feature.UPLOAD_BUDGET.on()) {
            return false;
        }
        try {
            if (q.isEmpty()) {
                record(frameIndex, 0, 0);
                return true;
            }
            UploadQueue.Drain d = Terrain.active()
                    ? q.drain(terrainBurst(Governor.intervalNs()), CATCH_UP_NS, 0)
                    : regular(q, freeBuffers);
            int ran = d.urgentRun() + d.deferredRun();
            long ns = d.urgentNs() + d.deferredNs();
            if (ran > 0) {
                double per = (double) ns / ran;
                avgGroupNs += 0.05 * (Math.min(per, 20_000_000.0) - avgGroupNs);
                groups += ran;
            }
            // Urgent uploads are vanilla work (they would run anyway); only the deferrable part is charged.
            Governor.charge(d.deferredNs());
            frames++;
            if (d.left() > 0) {
                deferredFrames++;
            }
            worstFrameNs = Math.max(worstFrameNs, ns);
            worstBurstNs = Math.max(worstBurstNs, (long) (Math.max(0, d.arrived()) * avgGroupNs));
            record(frameIndex, ns, d.left());
            return true;
        } catch (Throwable t) {
            Guard.fail(Feature.UPLOAD_BUDGET, t);
            return false;
        }
    }

    private static UploadQueue.Drain regular(UploadQueue q, int freeBuffers) {
        int pendingBefore = q.pendingGroups();
        int spread = Config.uploadSpreadFrames;
        if (freeBuffers == 0) {
            spread = Math.max(1, spread / 2);
        }
        double backlogNs = pendingBefore * avgGroupNs;
        // Without slack the backlog is spread over a few frames, but never makes a frame longer than a measured
        // share of the frame interval (a join burst would otherwise add tens of ms to a few frames: the 1% low).
        // Groups older than MAX_AGE_NS still run, so the backlog cannot starve.
        double spreadNs = backlogNs / spread;
        double interval = Governor.intervalNs();
        if (interval > 0 && Config.uploadFrameShare > 0) {
            spreadNs = Math.min(spreadNs, Math.max(Governor.floorNs(), Config.uploadFrameShare * interval));
        }
        long allowance = Math.max(Governor.remainingNs(), (long) spreadNs);
        return q.drain(allowance, MAX_AGE_NS, avgGroupNs);
    }

    private static void record(long frame, long ns, int left) {
        int i = (int) (ringCount % RING);
        RING_MS[i] = (float) (ns / 1e6);
        RING_LEFT[i] = left;
        RING_FRAME[i] = frame;
        ringCount++;
    }

    /** Upload ms recorded for {@code frame}, or -1 when that frame had no upload call. */
    public static float uploadMsAt(long frame) {
        long from = Math.max(0, ringCount - RING);
        for (long k = ringCount - 1; k >= from; k--) {
            int i = (int) (k % RING);
            if (RING_FRAME[i] == frame) {
                return RING_MS[i];
            }
            if (RING_FRAME[i] < frame) {
                break;
            }
        }
        return -1;
    }

    public static int backlogAt(long frame) {
        long from = Math.max(0, ringCount - RING);
        for (long k = ringCount - 1; k >= from; k--) {
            int i = (int) (k % RING);
            if (RING_FRAME[i] == frame) {
                return RING_LEFT[i];
            }
            if (RING_FRAME[i] < frame) {
                break;
            }
        }
        return 0;
    }

    public static void reset() {
        groups = 0;
        frames = 0;
        deferredFrames = 0;
        worstFrameNs = 0;
        worstBurstNs = 0;
    }

    public static String line() {
        if (!Feature.UPLOAD_BUDGET.on()) {
            return "Uploads: vanilla (budget off" + (Guard.failed(Feature.UPLOAD_BUDGET) ? ", failed" : "") + ")";
        }
        return String.format("Uploads: %d sections, avg %.0f us each, worst frame %.2f ms (largest burst %.1f ms est), spread over %d of %d frames",
                groups, avgGroupNs / 1e3, worstFrameNs / 1e6, worstBurstNs / 1e6, deferredFrames, frames);
    }
}
