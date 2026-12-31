package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Log;

import java.util.Locale;

/**
 * Occlusion only stays off where it measurably costs, on this machine: on a schedule, a short window runs without it and
 * one with it, and the terrain passes' own cost (render thread CPU plus GPU timer queries) decides, weighed with how
 * many sections the test culled.
 *
 * <ul>
 *   <li>Frames while the world loads or chunks still mesh heavily (uploads or a long build queue) do not count: they
 *       measure the builders, not occlusion. A window with too few calm frames is thrown away and run again later.</li>
 *   <li>The first verdict waits until the build and upload queues have been empty for 5 s. Windows are short (45
 *       frames each) and repeat every 900 to 3,600 frames and at least 15 to 60 s apart, so an early verdict cannot
 *       stick: the gaps go back to their minimum whenever the verdict changes.</li>
 *   <li>On a hardware GPU occlusion stays on unless it is clearly slower (more than 5% and 0.3 ms), or it culls almost
 *       nothing and costs more; the GPU work it saves grows with render distance and the CPU timers do not see all of
 *       it. On a software rasterizer (llvmpipe and friends read indirect draws on the CPU) it must not cost more than
 *       2%.</li>
 * </ul>
 */
final class OcclusionGate {
    private static final int WINDOW = 45;
    private static final int SKIP = 5;
    private static final int FIRST = 120;
    private static final int GAP_MIN = 900;
    private static final int GAP_MAX = 3600;
    /** A frame is busy when it uploaded more than this many section meshes, or the build queue is longer than BUSY_QUEUE. */
    private static final int BUSY_UPLOADS = 2;
    private static final int BUSY_QUEUE = 16;
    /** The world counts as settled after this long with an empty build queue and no uploads (first verdict only). */
    private static final long SETTLE_NS = 5000L * 1_000_000L;
    /** Re-probes are also at least this far apart in time (frame gaps alone are a second apart at high frame rates). */
    private static final long GAP_MIN_NS = 15_000L * 1_000_000L;
    private static final long GAP_MAX_NS = 60_000_000_000L;
    private static long gapNs = GAP_MIN_NS;
    private static long nextNs;
    private static long lastBusyNs = System.nanoTime();
    private static int verdicts;

    /** 0 = decided, 1 = window without occlusion, 2 = window with it. */
    private static int phase;
    private static int frames;
    private static long next = -1;
    private static int gap = GAP_MIN;
    private static boolean decision = true;
    private static double sumOff;
    private static int nOff;
    private static double sumOn;
    private static int nOn;
    private static double culledOn;
    private static double sectionsOn;
    private static double gpuOff;
    private static int calm;
    private static long lastUploads = -1;
    private static String last = "measuring";
    private static Boolean software;

    private OcclusionGate() {
    }

    /** Occlusion for the frame that is starting. */
    static boolean allowed() {
        return phase == 0 ? decision : phase == 2;
    }

    /** A measuring window is open: the terrain GPU spans must run (they feed the verdict). */
    static boolean measuring() {
        return phase != 0;
    }

    static void frame(long frame, double cpuMs, double culled, double sections, double gpuMs) {
        boolean busy = busy();
        calm = busy ? 0 : calm + 1;
        long now = System.nanoTime();
        if (busy || !idle()) {
            lastBusyNs = now;
        }
        if (phase == 0) {
            if (next < 0) {
                next = frame + FIRST;
            }
            boolean due = frame >= next && now >= nextNs && calm >= 30;
            // the first verdict waits until the world has settled: an empty build queue and no uploads for SETTLE_NS
            // (frame counts alone pass in a second on a fast GPU while chunks still load)
            boolean settled = verdicts > 0 || now - lastBusyNs >= SETTLE_NS;
            if (due && settled) {
                start();
            }
            return;
        }
        frames++;
        if (frames > SKIP && cpuMs > 0 && !busy) {
            if (phase == 1) {
                sumOff += cpuMs;
                nOff++;
            } else {
                sumOn += cpuMs;
                nOn++;
                culledOn += culled;
                sectionsOn += sections;
            }
        }
        if (frames < WINDOW) {
            return;
        }
        int counted = phase == 1 ? nOff : nOn;
        if (counted < (WINDOW - SKIP) / 2) {
            // mostly busy frames: not a measurement; try again once things are calm
            phase = 0;
            next = frame + 300;
            last = "waiting for a calm window";
            return;
        }
        if (phase == 1) {
            gpuOff = gpuMs;
            phase = 2;
            frames = 0;
            return;
        }
        double off = sumOff / nOff + gpuOff;
        double on = sumOn / nOn + gpuMs;
        double culledAvg = culledOn / nOn;
        double share = sectionsOn + culledOn > 0 ? culledOn / (sectionsOn + culledOn) : 0;
        boolean was = decision;
        if (software()) {
            decision = on <= off * 1.02;
        } else {
            boolean clearlySlower = on > off * 1.05 && on - off > 0.3;
            boolean useless = share < 0.02 && on > off;
            decision = !clearlySlower && !useless;
        }
        last = String.format(Locale.ROOT, "%s (with %.2f ms, without %.2f ms per frame, %.0f sections culled, %.0f%%)",
                decision ? "on" : "off", on, off, culledAvg, share * 100);
        if (was != decision || Terrain.STATS.gateVerdicts == 0) {
            Log.info("Terrain: occlusion " + last);
        }
        Terrain.STATS.gateVerdicts++;
        verdicts++;
        phase = 0;
        gap = was != decision ? GAP_MIN : Math.min(gap * 2, GAP_MAX);
        gapNs = was != decision ? GAP_MIN_NS : Math.min(gapNs * 2, GAP_MAX_NS);
        next = frame + gap;
        nextNs = now + gapNs;
    }

    private static void start() {
        phase = 1;
        frames = 0;
        sumOff = sumOn = 0;
        nOff = nOn = 0;
        culledOn = sectionsOn = 0;
    }

    /** Uploads in the last frame or a long build queue: the world is loading or chunks are meshing. */
    private static boolean busy() {
        long u = Terrain.STATS.uploads;
        long d = lastUploads < 0 ? 0 : u - lastUploads;
        lastUploads = u;
        if (Terrain.movingFast) {
            return true; // the test is off while the camera moves fast: nothing to compare
        }
        if (d > BUSY_UPLOADS) {
            return true;
        }
        try {
            var mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.level == null || mc.player == null) {
                return true;
            }
            var disp = mc.levelRenderer.getSectionRenderDispatcher();
            return disp == null || disp.getToBatchCount() > BUSY_QUEUE;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The build queue and the upload queue are empty. */
    private static boolean idle() {
        try {
            var disp = net.minecraft.client.Minecraft.getInstance().levelRenderer.getSectionRenderDispatcher();
            return disp != null && disp.getToBatchCount() == 0 && disp.getToUpload() == 0;
        } catch (Throwable t) {
            return true;
        }
    }

    private static boolean software() {
        if (software == null) {
            software = TerrainGl.softwareRenderer();
            Log.info("Terrain: occlusion gate for a " + (software ? "software rasterizer" : "hardware GPU"));
        }
        return software;
    }

    static String describe() {
        return phase == 0 ? last : "measuring (" + (phase == 1 ? "without" : "with") + ")";
    }

    static void reset() {
        phase = 0;
        frames = 0;
        next = -1;
        gap = GAP_MIN;
        gapNs = GAP_MIN_NS;
        nextNs = 0;
        verdicts = 0;
        lastBusyNs = System.nanoTime();
        calm = 0;
        decision = true;
        last = "measuring";
    }
}
