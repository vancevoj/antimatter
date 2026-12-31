package ee.vance.antimatter.scale;

import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.frame.FrameTimeline;
import ee.vance.antimatter.frame.GpuTimer;
import ee.vance.antimatter.frame.Governor;
import net.minecraft.client.Minecraft;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Feeds one {@link AdaptiveScale} from the running game (render thread): GPU samples from the frame timer, joins,
 * resizes, and the freezes (menus, the F3 screen, screenshots, panoramas, the Benchmark's trial world). The plain world
 * and shader packs each have one.
 */
final class AdaptiveDriver {
    static final long SCREENSHOT_HOLD_NS = 2 * AdaptiveScale.SECOND;
    private static volatile long screenshotNs;

    final AdaptiveScale scale;
    private final String name;
    /** Back in use after a pause: true starts again at the high scale, false keeps the scale and only re-samples. */
    private final boolean joinOnReturn;
    /** Frames after a change whose samples are still dropped (a consumer that applies the scale a frame later). */
    private final int changeLag;
    private Object connection, level;
    private int w, h;
    private boolean wasActive, benchmarkWorld;
    private long sampleFrame = -1, changeFrame, quietFrame = -1;
    long switches;

    AdaptiveDriver(AdaptiveScale scale, String name, boolean joinOnReturn, int changeLag) {
        this.scale = scale;
        this.name = name;
        this.joinOnReturn = joinOnReturn;
        this.changeLag = changeLag;
    }

    static void onScreenshot() {
        screenshotNs = Math.max(1, System.nanoTime());
    }

    /** Not in use this frame: the next frame in use starts with fresh samples and the settle time. */
    void idle() {
        if (wasActive && joinOnReturn) scale.join(System.nanoTime()); // nothing stale when it comes back into use
        wasActive = false;
    }

    /** Level frame start while in use: sample, then decide between {@code high} and {@code reduced}. */
    void frame(Minecraft mc, boolean zoomed, int high, int reduced, double thresholdMs) {
        long now = System.nanoTime();
        long frame = FrameTimeline.frameIndex();
        int ww = mc.getWindow().getWidth(), wh = mc.getWindow().getHeight();
        Object c = mc.getConnection();
        if (c != connection) {
            // a new world or server: the high scale first, then the settle time
            connection = c;
            level = mc.level;
            benchmarkWorld = benchmarkWorld(mc);
            scale.join(now);
            changeFrame = frame;
        } else if (!wasActive && joinOnReturn) {
            // back in use (a shader pack switched on, Auto chosen again): the high scale first, then the settle time
            level = mc.level;
            scale.join(now);
            changeFrame = frame;
        } else if (!wasActive || mc.level != level || ww != w || wh != h) {
            // resized, another dimension, or back from a shader pack or another setting: fresh samples and settle time
            level = mc.level;
            scale.hold(now);
            changeFrame = frame;
        }
        wasActive = true;
        w = ww;
        h = wh;
        long shot = screenshotNs;
        // menus, the F3 screen, screenshots, panoramas and the Benchmark: no decision, and their frames give no sample
        boolean frozen = zoomed || mc.gameRenderer.isPanoramicMode() || benchmarkWorld || mc.screen != null
                || mc.getDebugOverlay().showDebugScreen() || shot != 0 && now - shot < SCREENSHOT_HOLD_NS;
        if (frozen) quietFrame = frame;
        long sf = GpuTimer.lastSampleFrame();
        if (sf != sampleFrame) {
            sampleFrame = sf;
            // results arrive a few timed frames late: a sample from before the last change measured the other scale,
            // one from a frozen frame measured a menu, the F3 screen or a screenshot
            if (sf >= changeFrame && sf > quietFrame) {
                scale.sample(GpuTimer.lastGpuTime() / 1e6);
            }
        }
        boolean capped = Governor.verdict() == Governor.Verdict.IDLE;
        int before = scale.percent();
        int after = scale.update(now, high, reduced, Governor.cpuNs() / 1e6, capped, frozen, thresholdMs);
        if (after != before) {
            changeFrame = frame + changeLag;
            switches++;
            Log.info(String.format(Locale.ROOT, "Render scale auto%s: %d%% to %d%% (GPU %.1f ms)", name, before, after, scale.medianMs()));
        }
    }

    /** The Benchmark's own trial world (its folder name), where adaptive Auto never changes the scale. */
    private static boolean benchmarkWorld(Minecraft mc) {
        try {
            var server = mc.getSingleplayerServer();
            if (server == null) return false;
            Path n = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).toAbsolutePath().normalize().getFileName();
            return n != null && n.toString().startsWith("Antimatter-Benchmark-");
        } catch (Throwable t) {
            return false;
        }
    }
}
