package ee.vance.antimatter.hud;

import ee.vance.antimatter.client.GlowUi;
import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.serialization.Codec;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.hud.BakedGlyphHudAccess;
import ee.vance.antimatter.mixin.hud.FontHudAccess;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

/**
 * Small FPS counter or performance panel, chosen in Antimatter settings.
 *
 * <p>The number is an exponential average of the frame time (time constant half a second, weighted by time, so it is
 * frames over time like a real average), updated on every presented frame. It changes only once the average has moved
 * clearly away from what is shown (no plus or minus one flicker), and each changed digit rolls vertically into the new
 * one like an odometer, about 120 ms, cut to its cell by cutting the glyph quad (no scissor, no state change) and fading
 * with the roll. Muted
 * colour, soft shadow, slightly smaller than GUI text where the GUI scale allows it with whole screen pixels.
 *
 * <p>Cost: the glyphs are looked up and written straight into the GUI's text buffer (one batched quad run, the same
 * draw as other HUD text); nothing is allocated per frame. With frame generation it reads "FG FPS 480 (240 real)".
 */
public final class FpsOverlay {
    public enum Mode {
        OFF("off"), FPS("fps"), PERFORMANCE("performance");

        public final String id;

        Mode(String id) {
            this.id = id;
        }

        static Mode of(String id) {
            return switch (id) {
                case "fps", "left", "right" -> FPS;
                case "performance" -> PERFORMANCE;
                default -> OFF;
            };
        }
    }

    private static PerformanceOverlay panel;

    static boolean right() {
        return Config.hudCorner.equals("right") || Config.hudCorner.equals("bottomRight");
    }

    static boolean bottom() {
        return Config.hudCorner.equals("bottomLeft") || Config.hudCorner.equals("bottomRight");
    }

    /** Round each glyph texel to a whole pixel so it stays sharp at non-default GUI scales. */
    static float scale(Minecraft mc) {
        int guiScale = Math.max(1, (int) Math.round(mc.getWindow().getGuiScale()));
        int normal = Math.max(1, Math.round(guiScale * 0.75F));
        int size = switch (Config.hudSize) {
            case "small" -> Math.max(1, normal - 1);
            case "large" -> normal + 1;
            default -> normal;
        };
        return (float) size / guiScale;
    }

    /** Averaging time constant of the frame time, ns. */
    private static final double TAU = 0.5e9;
    /** One digit's roll into the next value, ns. */
    private static final long ROLL = 120_000_000L;
    /** The shown number changes at most twice a second; each change still rolls in over ROLL. */
    private static final long STEP = 500_000_000L;
    /** Text and shadow colours: light grey, not white; a faint dark shadow one texel down and right. */
    private static final int TEXT_RGB = 0xC8CCD0;
    private static final int TEXT_A = 0xD8;
    private static final int SHADOW_A = 0x50;
    /** Distance between digits on the rolling strip (the font's line height). */
    private static final float CELL = 9.0F;
    /** Glyph rows a rolling digit is cut to (the default font's digits are 8 tall). */
    private static final float GLYPH = 8.0F;
    private static final int LIGHT = 15728880;
    private static final int MAX = 99999;

    // averages, written on every real present (render thread)
    private static long lastPresent;
    /** Mean frame time, ns (0 until the first interval). */
    private static double meanNs;
    /** Mean generated frames per real frame (frame generation on the render thread). */
    private static double meanExtra;
    private static int extraSinceReal;
    /** Mean frames shown by frame generation's present thread per real frame (real and generated). */
    private static double meanShown;
    /** The present thread's count at the last real frame, -1 while it is not running. */
    private static long lastPresents = -1;

    /** One rolling number. */
    static final class Roller {
        int shown = -1;
        int prev = -1;
        long rollStart;
        boolean up;

        /** Moves to the average when it has clearly left the shown value, at most twice a second, never mid-roll. */
        void track(double value, long now) {
            if (value != value) {
                return;
            }
            int target = (int) Math.min(MAX, Math.max(0, Math.round(value)));
            if (shown < 0) {
                shown = target;
                prev = target;
                rollStart = now - ROLL;
                return;
            }
            if (now - rollStart < STEP || target == shown) {
                return;
            }
            // hysteresis: three quarters of a unit, a little more at very high rates where frame times are noisier
            double band = Math.max(0.75, value * 0.002);
            if (Math.abs(value - shown) < band) {
                return;
            }
            up = target > shown;
            prev = shown;
            shown = target;
            rollStart = now;
        }

        /** 0 at the start of a roll, 1 when settled. Eased out (fast start, soft landing). */
        float progress(long now) {
            long t = now - rollStart;
            if (t >= ROLL) {
                return 1.0F;
            }
            float x = 1.0F - (float) t / ROLL;
            return 1.0F - x * x * x;
        }

        void reset() {
            shown = -1;
            prev = -1;
        }
    }

    /** Leave the rolling counter and glyph buffers unallocated when the overlay is off. */
    private static final class Draw {
        private static final Roller FPS = new Roller();
        private static final Roller REAL = new Roller();

        private static final Matrix4f M = new Matrix4f();
        private static final Vector3f V = new Vector3f();
        private static final int[] LABEL_FPS = " FPS".codePoints().toArray();
        private static final int[] LABEL_FG = "FG FPS ".codePoints().toArray();
        private static final int[] LABEL_OPEN = " (".codePoints().toArray();
        private static final int[] LABEL_REAL = " real)".codePoints().toArray();
    }

    // per draw
    private static FontSet fontSet;
    private static VertexConsumer buffer;
    private static RenderType bufferType;
    private static MultiBufferSource source;
    private static boolean shadowPass;
    private static float cellW;
    private static long drawNow;
    /** Glyph path unusable here (a mod replaced font classes): plain string, rebuilt only when the numbers change. */
    private static boolean plain;
    private static String plainText = "";
    private static int plainA = -2;
    private static int plainB = -2;

    private FpsOverlay() {
    }

    public static Mode mode() {
        return Mode.of(Config.hudFps);
    }

    public static OptionInstance<Mode> option() {
        return new OptionInstance<>(
                "antimatter.options.fpsOverlay",
                OptionInstance.cachedConstantTooltip(Component.translatable("antimatter.options.fpsOverlay.tooltip")),
                (caption, value) -> Component.translatable("antimatter.options.fpsOverlay." + value.id),
                new OptionInstance.Enum<>(List.of(Mode.values()), Codec.STRING.xmap(Mode::of, m -> m.id)),
                mode(),
                value -> {
                    if (Config.hudFps.equals("right")) {
                        Config.set("hud.corner", Config.hudCorner);
                    }
                    Config.hudFps = value.id;
                    panel = null;
                    meanNs = 0;
                    lastPresent = lastPresents = -1;
                    extraSinceReal = 0;
                    Draw.FPS.reset();
                    Draw.REAL.reset();
                    Config.set("hud.fps", value.id);
                });
    }

    private static Mode active() {
        return "off".equals(Config.hudFps) || !Feature.HUD.on() ? Mode.OFF : mode();
    }

    /** Every real frame's present. A few multiplies, no allocation. */
    public static void onFrame(long now) {
        if (active() == Mode.OFF) {
            return;
        }
        long dt = now - lastPresent;
        lastPresent = now;
        int extra = extraSinceReal;
        extraSinceReal = 0;
        // frame generation's present thread: what it showed since the last real frame (a volatile read, no allocation)
        long presents = ee.vance.antimatter.fg.FgPresenter.running() ? ee.vance.antimatter.fg.FgPresenter.presents() : -1;
        long shown = presents >= 0 && lastPresents >= 0 ? presents - lastPresents : -1;
        lastPresents = presents;
        if (dt <= 0 || dt > 1_000_000_000L) {
            // first frame, or a stop (loading, a debugger): start over instead of averaging the pause in
            meanNs = 0;
            return;
        }
        if (meanNs == 0) {
            meanNs = dt;
            meanExtra = extra;
            meanShown = Math.max(0, shown);
            return;
        }
        // time-weighted: a long frame counts for its length, so 1 / mean is frames over time
        double a = dt / (TAU + dt);
        meanNs += a * (dt - meanNs);
        meanExtra += a * (extra - meanExtra);
        if (shown >= 0) {
            // presents per real frame with the same weights: real rate times this is the presents delta over time
            meanShown += a * (shown - meanShown);
        } else {
            meanShown = 0;
        }
    }

    /** Frames shown per second with frame generation on: the present thread's presents, or real plus generated. */
    private static double shownFps(double real) {
        if (meanShown > 0 && lastPresents >= 0) {
            return real * meanShown;
        }
        return real * (1.0 + meanExtra);
    }

    /** A frame presented by frame generation (not a real frame). */
    public static void onExtraFrame() {
        if (active() != Mode.OFF && Feature.PROBE.onAtStart()) {
            extraSinceReal++;
        }
    }

    /** Averaged real frames per second while a display is enabled (0 before the first interval). */
    public static double realFps() {
        return meanNs > 0 ? 1e9 / meanNs : 0;
    }

    public static void render(GuiGraphics g, DeltaTracker delta) {
        if (ee.vance.antimatter.bench.Bench.running()) {   // nothing else is drawn over what is measured
            GlowUi.benchmark(g);
            return;
        }
        Mode m = active();
        if (m == Mode.OFF) {
            return;
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.options.hideGui || mc.getDebugOverlay().showDebugScreen() || m == Mode.PERFORMANCE && mc.screen != null) {
                panel = null;
                return;
            }
            if (!Feature.PROBE.onAtStart()) {
                Draw.FPS.track(mc.getFps(), System.nanoTime());
            }
            if (meanNs <= 0 && Draw.FPS.shown < 0) {
                return;
            }
            long now = System.nanoTime();
            boolean fg = meanNs > 0 && (ee.vance.antimatter.fg.FrameGen.active() || ee.vance.antimatter.fg.FgPresenter.running());
            double real = realFps();
            if (meanNs > 0) {
                // frames actually presented (by the present thread, or real swaps plus generated ones), not real frames
                // times the setting: honest when the multiplier lowers itself
                Draw.FPS.track(fg ? shownFps(real) : real, now);
                if (fg) {
                    Draw.REAL.track(real, now);
                }
            }
            if (!fg) {
                Draw.REAL.reset();
            }
            if (m == Mode.PERFORMANCE) {
                if (panel == null) {
                    panel = new PerformanceOverlay();
                }
                panel.render(g, mc, now, Draw.FPS.shown, fg ? Draw.REAL.shown : -1);
                return;
            }
            if (plain) {
                renderPlain(g, mc, fg);
                return;
            }
            Font font = mc.font;
            if (font.getClass() != Font.class) {
                usePlain("the font renderer is replaced by " + font.getClass().getName());
                renderPlain(g, mc, fg);
                return;
            }
            fontSet = ((FontHudAccess) font).antimatter$hudFontSet(Style.DEFAULT_FONT);
            drawNow = now;
            // widest digit: every digit cell is this wide, so a rolling digit never moves sideways
            cellW = 0;
            for (int d = 0; d < 10; d++) {
                cellW = Math.max(cellW, fontSet.getGlyphInfo('0' + d, false).getAdvance(false));
            }
            float w = fg
                    ? width(Draw.LABEL_FG) + numberWidth(Draw.FPS) + width(Draw.LABEL_OPEN) + numberWidth(Draw.REAL) + width(Draw.LABEL_REAL)
                    : numberWidth(Draw.FPS) + width(Draw.LABEL_FPS);
            int guiScale = Math.max(1, (int) Math.round(mc.getWindow().getGuiScale()));
            float s = scale(mc);
            int texel = Math.round(guiScale * s);
            float x = right() ? g.guiWidth() - 2.0F - w * s : 2.0F;
            float y = bottom() ? g.guiHeight() - 2.0F - CELL * s : 2.0F;
            x = Math.round(x * guiScale) / (float) guiScale;
            Draw.M.set(g.pose().last().pose()).translate(x, y, 0.0F).scale(s, s, 1.0F);
            source = g.bufferSource();
            buffer = null;
            bufferType = null;
            // vanilla's order: the whole shadow first, then the text slightly in front of it
            for (int pass = 0; pass < 2; pass++) {
                shadowPass = pass == 0;
                float o = shadowPass ? 1.0F : 0.0F;
                float cx = o;
                if (fg) {
                    cx = run(Draw.LABEL_FG, cx, o);
                    cx = number(Draw.FPS, cx, o, texel);
                    cx = run(Draw.LABEL_OPEN, cx, o);
                    cx = number(Draw.REAL, cx, o, texel);
                    run(Draw.LABEL_REAL, cx, o);
                } else {
                    cx = number(Draw.FPS, cx, o, texel);
                    run(Draw.LABEL_FPS, cx, o);
                }
            }
            buffer = null;
            bufferType = null;
            source = null;
            fontSet = null;
            g.flush();
        } catch (Throwable t) {
            buffer = null;
            source = null;
            fontSet = null;
            Guard.fail(Feature.HUD, t);
        }
    }

    private static void usePlain(String why) {
        plain = true;
        Log.info("FPS overlay: plain text (" + why + ")");
    }

    private static void renderPlain(GuiGraphics g, Minecraft mc, boolean fg) {
        int a = Draw.FPS.shown;
        int b = fg ? Draw.REAL.shown : -1;
        if (a != plainA || b != plainB) {
            plainA = a;
            plainB = b;
            plainText = a < 0 ? "" : fg ? "FG FPS " + a + " (" + b + " real)" : a + " FPS";
        }
        if (plainText.isEmpty()) {
            return;
        }
        int w = mc.font.width(plainText);
        float s = scale(mc);
        g.pose().pushPose();
        try {
            g.pose().translate(right() ? g.guiWidth() - w * s - 2 : 2, bottom() ? g.guiHeight() - CELL * s - 2 : 2, 0);
            g.pose().scale(s, s, 1);
            g.drawString(mc.font, plainText, 0, 0, (TEXT_A << 24) | TEXT_RGB, true);
        } finally {
            g.pose().popPose();
        }
    }

    private static float width(int[] cps) {
        float w = 0;
        for (int cp : cps) {
            w += fontSet.getGlyphInfo(cp, false).getAdvance(false);
        }
        return w;
    }

    static int digits(int v) {
        int n = 1;
        while (v >= 10) {
            v /= 10;
            n++;
        }
        return n;
    }

    /** Cells of a number now: the wider of the two values while rolling, so a digit can roll in from or out to blank. */
    private static int cells(Roller r, long now) {
        if (r.shown < 0) {
            return 1;
        }
        return r.progress(now) < 1.0F ? Math.max(digits(r.shown), digits(r.prev)) : digits(r.shown);
    }

    private static float numberWidth(Roller r) {
        return cells(r, drawNow) * cellW;
    }

    private static float run(int[] cps, float x, float y) {
        for (int cp : cps) {
            GlyphInfo info = fontSet.getGlyphInfo(cp, false);
            glyph(fontSet.getGlyph(cp), x, y, -1e9F, 1e9F, 1.0F);
            x += info.getAdvance(false);
        }
        return x;
    }

    /**
     * Draws a rolling number in its cells; returns the x after it. A rolling digit is cut to the glyph rows of its
     * cell ({@code GLYPH} tall, the strip pitch is one texel more, so the leaving digit is gone before the roll ends)
     * and fades with how much of the roll is left, so no sliver lingers at the cell's edge.
     */
    private static float number(Roller r, float x, float y, int texel) {
        long now = drawNow;
        int n = cells(r, now);
        float p = r.progress(now);
        int cur = Math.max(0, r.shown);
        int old = Math.max(0, r.prev);
        int curDigits = digits(cur);
        int oldDigits = digits(old);
        float top = y;
        float bottom = y + GLYPH;
        int pow = 1;
        for (int i = 1; i < n; i++) {
            pow *= 10;
        }
        for (int i = n - 1; i >= 0; i--) {
            // cell i counts from the right; the leftmost cell is drawn first
            int dNew = i < curDigits ? (cur / pow) % 10 : -1;
            int dOld = i < oldDigits ? (old / pow) % 10 : -1;
            float cx = x + (n - 1 - i) * cellW;
            if (p >= 1.0F || dNew == dOld) {
                digit(dNew, cx, y, -1e9F, 1e9F, 1.0F);
            } else {
                // odometer: going up, the old digit leaves through the top and the new one comes in from below
                float off = (1.0F - p) * CELL;
                off = Math.round(off * texel) / (float) texel; // whole screen pixels, so rows of texels stay crisp
                float sign = r.up ? 1.0F : -1.0F;
                digit(dOld, cx, y - sign * (CELL - off), top, bottom, 1.0F - p);
                digit(dNew, cx, y + sign * off, top, bottom, p);
            }
            pow /= 10;
        }
        return x + n * cellW;
    }

    private static void digit(int d, float x, float y, float top, float bottom, float alpha) {
        if (d < 0) {
            return;
        }
        int cp = '0' + d;
        // centred in the cell (all vanilla digits are one width; resource pack fonts may not be)
        float pad = (cellW - fontSet.getGlyphInfo(cp, false).getAdvance(false)) * 0.5F;
        glyph(fontSet.getGlyph(cp), x + pad, y, top, bottom, alpha);
    }

    /** One glyph quad, cut to [top, bottom] with its UVs cut to match. */
    private static void glyph(BakedGlyph glyph, float x, float y, float top, float bottom, float alpha) {
        if (glyph.getClass() != BakedGlyph.class) {
            return; // EmptyGlyph (space) draws nothing; a foreign glyph class is skipped rather than drawn unclipped
        }
        BakedGlyphHudAccess a = (BakedGlyphHudAccess) glyph;
        float y0 = y + a.antimatter$up();
        float y1 = y + a.antimatter$down();
        float v0 = a.antimatter$v0();
        float v1 = a.antimatter$v1();
        if (y0 < top || y1 > bottom) {
            float c0 = Math.max(y0, top);
            float c1 = Math.min(y1, bottom);
            if (c1 <= c0) {
                return;
            }
            float k = (v1 - v0) / (y1 - y0);
            float nv0 = v0 + (c0 - y0) * k;
            v1 = nv0 + (c1 - c0) * k;
            v0 = nv0;
            y0 = c0;
            y1 = c1;
        }
        RenderType type = glyph.renderType(Font.DisplayMode.NORMAL);
        if (type != bufferType) {
            buffer = source.getBuffer(type);
            bufferType = type;
        }
        float x0 = x + a.antimatter$left();
        float x1 = x + a.antimatter$right();
        float u0 = a.antimatter$u0();
        float u1 = a.antimatter$u1();
        if (shadowPass) {
            quad(x0, x1, y0, y1, 0.0F, 0, 0, 0, (int) (SHADOW_A * alpha), u0, u1, v0, v1);
        } else {
            // Font's shadow offset: the text sits just in front of its shadow
            quad(x0, x1, y0, y1, 0.03F, TEXT_RGB >> 16 & 0xFF, TEXT_RGB >> 8 & 0xFF, TEXT_RGB & 0xFF, (int) (TEXT_A * alpha), u0, u1, v0, v1);
        }
    }

    /** {@code BakedGlyph.render}'s corner order. */
    private static void quad(float x0, float x1, float y0, float y1, float z, int r, int g, int b, int a, float u0, float u1, float v0, float v1) {
        vertex(x0, y0, z, r, g, b, a, u0, v0);
        vertex(x0, y1, z, r, g, b, a, u0, v1);
        vertex(x1, y1, z, r, g, b, a, u1, v1);
        vertex(x1, y0, z, r, g, b, a, u1, v0);
    }

    private static void vertex(float x, float y, float z, int r, int g, int b, int a, float u, float v) {
        Draw.M.transformPosition(x, y, z, Draw.V);
        buffer.addVertex(Draw.V.x, Draw.V.y, Draw.V.z).setColor(r, g, b, a).setUv(u, v).setLight(LIGHT);
    }
}
