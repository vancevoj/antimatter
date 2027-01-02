package rip.antimatter.hud;

import rip.antimatter.core.Config;
import rip.antimatter.early.Surface;
import net.minecraft.client.Minecraft;

/** Render only in the active game, at a whole number of display pixels per font texel. */
public final class FpsOverlay {
    public enum Mode {
        OFF("off"), FPS("fps"), PERFORMANCE("performance");

        public final String id;

        Mode(String id) {
            this.id = id;
        }

        static Mode of(String id) {
            switch (id) {
                case "fps": case "left": case "right": return FPS;
                case "performance": return PERFORMANCE;
                default: return OFF;
            }
        }
    }

    private static PerformanceOverlay panel;

    static boolean right() {
        return corner.equals("right") || corner.equals("bottomRight");
    }

    static boolean bottom() {
        return corner.equals("bottomLeft") || corner.equals("bottomRight");
    }

    /** Round each glyph texel to a whole pixel so it stays sharp at non-default GUI scales. */
    static float scale(int guiScale) {
        int normal = Math.max(1, Math.round(guiScale * 0.75F));
        int size;
        switch (sizeName) {
            case "small": size = Math.max(1, normal - 1); break;
            case "large": size = normal + 1; break;
            default: size = normal; break;
        }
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
    private static final int MAX = 99999;

    // averages, written on every real present (render thread)
    private static long lastPresent;
    /** Mean frame time, ns (0 until the first interval). */
    private static double meanNs;
    /** Mean generated frames per real frame (frame generation on the render thread). */
    private static double meanExtra;
    private static int extraSinceReal;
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

        static final Surface GUI = new Surface();
        static final String[] DIGITS = {"0","1","2","3","4","5","6","7","8","9"};
    }

    private static long revision = -1;
    private static Mode mode = Mode.OFF;
    private static String corner, sizeName;
    private static float cellW;
    private static boolean shadowPass;
    private static long drawNow;

    private FpsOverlay() {}

    public static Mode active() {
        if (revision != Config.revision()) {
            revision = Config.revision();
            Mode next = rip.antimatter.core.Feature.HUD.on() ? Mode.of(Config.text("hud.fps", "off")) : Mode.OFF;
            corner = Config.text("hud.corner", "left");
            sizeName = Config.text("hud.size", "normal");
            if (next != mode) {
                panel = null;
                meanNs = lastPresent = 0;
                if (mode != Mode.OFF) {
                    Draw.FPS.reset();
                    Draw.REAL.reset();
                }
            }
            mode = next;
        }
        return mode;
    }

    public static void onFrame(long now) {
        if (active() == Mode.OFF) {
            return;
        }
        long dt = now - lastPresent;
        lastPresent = now;
        int extra = extraSinceReal;
        extraSinceReal = 0;
        if (dt <= 0 || dt > 1_000_000_000L) {
            // first frame, or a stop (loading, a debugger): start over instead of averaging the pause in
            meanNs = 0;
            return;
        }
        if (meanNs == 0) {
            meanNs = dt;
            meanExtra = extra;
            return;
        }
        // time-weighted: a long frame counts for its length, so 1 / mean is frames over time
        double a = dt / (TAU + dt);
        meanNs += a * (dt - meanNs);
        meanExtra += a * (extra - meanExtra);
    }

    /** Frames shown per second with frame generation on: the present thread's presents, or real plus generated. */
    private static double shownFps(double real) {
        return real * (1.0 + meanExtra);
    }

    /** A frame presented by frame generation (not a real frame). */
    public static void onExtraFrame() {
        if (active() != Mode.OFF) {
            extraSinceReal++;
        }
    }

    /** Averaged real frames per second while a display is enabled (0 before the first interval). */
    public static double realFps() {
        return meanNs > 0 ? 1e9 / meanNs : 0;
    }

    public static void render() {
        Mode kind = active();
        if (kind == Mode.OFF || meanNs <= 0) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.gameSettings.hideGUI || mc.gameSettings.showDebugInfo || mc.thePlayer == null
                || kind == Mode.PERFORMANCE && mc.currentScreen != null) {
            panel = null;
            return;
        }
        long now = System.nanoTime();
        double real = realFps();
        boolean fg = meanExtra > .1;
        Draw.FPS.track(fg ? shownFps(real) : real, now);
        if (fg) Draw.REAL.track(real, now);
        else Draw.REAL.reset();
        Surface g = Draw.GUI;
        g.begin(mc);
        try {
            if (kind == Mode.PERFORMANCE) {
                if (panel == null) panel = new PerformanceOverlay();
                panel.render(g, mc, now, Draw.FPS.shown, fg ? Draw.REAL.shown : -1);
            } else counter(g, now, fg);
        } finally {
            g.end();
        }
    }

    private static void counter(Surface g, long now, boolean fg) {
        drawNow = now;
        cellW = 0;
        for (String d : Draw.DIGITS) cellW = Math.max(cellW, g.width(d));
        float w = fg ? g.width("FG FPS ") + numberWidth(Draw.FPS) + g.width(" (") + numberWidth(Draw.REAL)
                + g.width(" real)") : numberWidth(Draw.FPS) + g.width(" FPS");
        int factor = g.factor();
        float s = scale(factor);
        float x = right() ? g.guiWidth() - 2 - w * s : 2;
        float y = bottom() ? g.guiHeight() - 2 - CELL * s : 2;
        g.place(Math.round(x * factor) / (float) factor, y, s);
        int texel = Math.round(factor * s);
        for (int pass = 0; pass < 2; pass++) {
            shadowPass = pass == 0;
            float o = shadowPass ? 1 : 0;
            float cx = o;
            if (fg) cx = run("FG FPS ", cx, o);
            cx = number(Draw.FPS, cx, o, texel);
            if (fg) {
                cx = run(" (", cx, o);
                cx = number(Draw.REAL, cx, o, texel);
                run(" real)", cx, o);
            } else run(" FPS", cx, o);
        }
    }

    private static int color(float alpha) {
        return shadowPass ? Math.round(alpha * SHADOW_A) << 24 : (Math.round(alpha * TEXT_A) << 24) | TEXT_RGB;
    }

    private static float run(String s, float x, float y) {
        Draw.GUI.text(s, x, y, 1, color(1));
        return x + Draw.GUI.width(s);
    }

    private static void digit(int d, float x, float y, float top, float bottom, float alpha) {
        if (d < 0 || alpha < .01f) return;
        boolean clip = top > -100;
        if (clip) Draw.GUI.clip(x - 1, top, x + cellW + 1, bottom);
        Draw.GUI.text(Draw.DIGITS[d], x, y, 1, color(alpha));
        if (clip) Draw.GUI.unclip();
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

}
