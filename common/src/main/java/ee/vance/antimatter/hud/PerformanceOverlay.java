package ee.vance.antimatter.hud;

import ee.vance.antimatter.client.GlowUi;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.early.Glow;
import ee.vance.antimatter.frame.FrameTimeline;
import ee.vance.antimatter.frame.GpuTimer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** Render-thread state, created only for Performance. All measurements are from this Minecraft session. */
final class PerformanceOverlay {
    private FrameHistory history;
    private long lastFrame, nextRefresh;
    private CompletableFuture<SessionActivity.Sample> job;
    private SessionActivity.Sample sample;
    private final Glow.Overlay o = new Glow.Overlay();
    private long usual = 1;

    private void update(Minecraft mc, long now, int displayed, int real) {
        long frame = FrameTimeline.frameIndex();
        if (history == null || frame > lastFrame + 1) {
            history = new FrameHistory();
            sample = null;
            job = null;
            nextRefresh = now;
            o.cpu = "Measuring";
            o.low = o.thread = o.share = o.memory = "";
            o.used = 0;
        } else if (frame != lastFrame) {
            history.add(now, (long) FrameTimeline.lastInterval());
        }
        lastFrame = frame;
        if (job != null && job.isDone()) {
            boolean starting = sample == null;
            sample = job.getNow(null);
            job = null;
            o.cpu = sample.cores() < 0 ? (starting ? "Measuring" : "Unavailable") : String.format(Locale.ROOT, "%.1f cores", sample.cores());
            o.thread = sample.busiest();
            o.share = o.thread.isBlank() ? "" : Math.round(sample.fraction() * 100) + "%";
            if (!starting && o.thread.isBlank()) {
                o.thread = "Thread time unavailable";
            }
            o.memory = String.format(Locale.ROOT, "%.1f / %.1f GB", sample.used() / 1073741824.0, sample.limit() / 1073741824.0);
            o.used = (float) ((double) sample.used() / sample.limit());
            o.low = sample.low() < 0 ? "" : "1% low " + sample.low();
        }
        if (job == null && (sample == null || sample.due(now))) {
            SessionActivity.Sample previous = sample;
            long[] intervals = history.snapshot();
            job = CompletableFuture.supplyAsync(() -> SessionActivity.read(previous, intervals), Util.backgroundExecutor());
        }
        if (now >= nextRefresh) {
            o.fps = String.valueOf(displayed);
            usual = history.usualPeak();
            // with frame generation the big number counts generated frames too: say how many are real
            o.frame = real < 0 ? String.format(Locale.ROOT, "%.1f ms", history.mean() / 1e6) : real + " real";
            o.gpu = Feature.PROBE.on() && GpuTimer.supported() && GpuTimer.gpuTime() > 0
                    ? String.format(Locale.ROOT, "%.2f ms", GpuTimer.gpuTime() / 1e6) : "Unavailable";
            nextRefresh = now + 500_000_000L;
        }
    }

    void render(GuiGraphics g, Minecraft mc, long now, int shown, int real) {
        update(mc, now, shown, real);
        for (int i = 0; i < Glow.BARS; i++) { // the usual fills a third, so hitches show on slow and on fast computers
            long peak = history.peak(i);
            o.bars[i] = (float) (peak / (3.0 * usual));
            o.slow[i] = FrameHistory.slow(peak, usual);
        }
        int w = Glow.OVERLAY_W, h = Glow.OVERLAY_H;
        // Keep a full half of even a small window clear. A whole physical pixel per texel keeps the text readable.
        int maxSize = Math.min(mc.getWindow().getWidth() / (2 * w), mc.getWindow().getHeight() / (2 * h));
        float s = Math.min(FpsOverlay.scale(mc), (float) Math.max(1, maxSize) / (float) mc.getWindow().getGuiScale());
        float x = FpsOverlay.right() ? g.guiWidth() - w * s - 4 : 4;
        float top = FpsOverlay.bottom() ? g.guiHeight() - h * s - 4 : 4;
        if (FpsOverlay.right() && !FpsOverlay.bottom() && mc.player != null && !mc.player.getActiveEffects().isEmpty()) {
            top += 52;
        }
        if (FpsOverlay.bottom() && x < g.guiWidth() / 2 + 93 && x + w * s > g.guiWidth() / 2 - 93) {
            top -= 54;
        }
        g.pose().pushPose();
        try {
            g.pose().translate(x, Math.max(2, top), 0);
            g.pose().scale(s, s, 1);
            GlowUi.overlay(g, o, s);
        } finally {
            g.pose().popPose();
        }
    }
}
