package rip.antimatter.early;

import java.util.Map;

/**
 * The look of Video Settings: black, white light, sharp edges. The pointer carries a lamp, and the edges of what is
 * near it catch the light. Every slider shows what it changes, every switch has a sign that lights up. All of it is
 * rectangles whose four corners have a colour of their own, plus text, so the early window and every version of the
 * game draw the same picture. Render thread.
 */
public final class Glow {
    /** What a version of the game has to be able to draw. Colours are ARGB, places in interface units, parts of a unit allowed. */
    public interface Canvas {
        void quad(float x0, float y0, float x1, float y1, int topLeft, int topRight, int bottomLeft, int bottomRight);

        void text(String s, float x, float y, float scale, int argb);

        int width(String s);

        /** One pixel of the screen in interface units. */
        float pixel();
    }

    /** What a control remembers from one picture to the next, so that nothing jumps. */
    public static final class State {
        float hover, on, at;
        /** How far the light inside has come, 0 to 1, evenly in time, and whether it opens or closes. */
        float run;
        boolean opens;
        /** When it was drawn last: every control has its own clock, so it moves on every screen. */
        long seen;
        /** Seconds the pointer was on it: what moves in a control moves then, and stands still otherwise. */
        double ran;
        boolean fresh = true;
        int index = -1;
        /** A lock: whether it was closed in the picture before, and the light of its closing, 1 to 0. */
        boolean shut;
        float flash;
    }

    /** What a slider is made of. */
    public enum Track { LINE, CHUNKS, TICKS, FRAMES, LIGHT, FACES, MIPS, BLEND, WAVE, SPEED, GLINT, SHIMMER, BLUR, DIM, PIXELS, SPIKES, STEPS, CLOUDS, RAIN, FADE }

    private static final int INK = 0x050507, SNOW = 0xF7F9FF;
    private static final float TEXT = 1f, QUIET = .62f, OFF = .34f;

    private static float lampX = -4000, lampY = -4000, lamp;
    private static double time, run;
    private static long last;

    private Glow() {
    }

    // ---- light

    /** Once per picture, before anything else. {@code there}: the pointer is in the window and in use. */
    public static void frame(float x, float y, boolean there) {
        long now = System.nanoTime();
        boolean first = last == 0 || now - last > 400_000_000L;
        if (!first) time += (now - last) / 1e9;
        last = now;
        if (first) {
            lampX = x;
            lampY = y;
            lamp = 0;
        }
        pointer(x, y, there);
    }

    /** Where the pointer is, for screens that have no picture of ours behind them. */
    public static void pointer(float x, float y, boolean there) {
        lampX = x;
        lampY = y;
        lamp = there ? 1 : 0;
    }

    static double seconds() {
        return time;
    }

    private static float go(float from, float to, float reach) {
        return to - (to - from) * (float) Math.exp(-reach);
    }

    private static float near(float x, float y) {
        float dx = x - lampX, dy = y - lampY;
        return .5f * lamp * (float) Math.exp(-(dx * dx + dy * dy) / 2600);
    }

    static int white(float alpha) {
        return alpha <= 0 ? SNOW : Math.min(255, (int) (alpha * 255)) << 24 | SNOW;
    }

    static int ink(float alpha) {
        return Math.min(255, (int) (alpha * 255)) << 24 | INK;
    }

    static void box(Canvas c, float x0, float y0, float x1, float y1, int argb) {
        if (x1 > x0 && y1 > y0 && argb >>> 24 != 0) c.quad(x0, y0, x1, y1, argb, argb, argb, argb);
    }

    private static final float[] FALL = {1, .52f, .22f, .06f, 0};

    /** A little light around a bright thing. */
    static void halo(Canvas c, float x0, float y0, float x1, float y1, float r, float a) {
        a *= .5f;
        r *= .7f;
        if (a < .004f) return;
        int n = FALL.length - 1;
        for (int i = 0; i < n; i++) {
            float p = r * i / n, q = r * (i + 1) / n;
            int in = white(a * FALL[i]), out = white(a * FALL[i + 1]);
            if (x1 > x0) {
                c.quad(x0, y0 - q, x1, y0 - p, out, out, in, in);
                c.quad(x0, y1 + p, x1, y1 + q, in, in, out, out);
            }
            if (y1 > y0) {
                c.quad(x0 - q, y0, x0 - p, y1, out, in, out, in);
                c.quad(x1 + p, y0, x1 + q, y1, in, out, in, out);
            }
            for (int j = 0; j < n; j++) {
                float s = r * j / n, t = r * (j + 1) / n;
                float d00 = fall(i, j) * a, d10 = fall(i + 1, j) * a, d01 = fall(i, j + 1) * a, d11 = fall(i + 1, j + 1) * a;
                if (d00 < .004f) continue;
                int a00 = white(d00), a10 = white(d10), a01 = white(d01), a11 = white(d11);
                c.quad(x1 + p, y1 + s, x1 + q, y1 + t, a00, a10, a01, a11);
                c.quad(x0 - q, y1 + s, x0 - p, y1 + t, a10, a00, a11, a01);
                c.quad(x1 + p, y0 - t, x1 + q, y0 - s, a01, a11, a00, a10);
                c.quad(x0 - q, y0 - t, x0 - p, y0 - s, a11, a01, a10, a00);
            }
        }
    }

    private static float fall(int i, int j) {
        float d = (float) Math.sqrt(i * i + j * j), n = FALL.length - 1;
        if (d >= n) return 0;
        int k = (int) d;
        return FALL[k] + (FALL[k + 1] - FALL[k]) * (d - k);
    }

    static float line(Canvas c) {
        float p = c.pixel();
        return Math.max(1, Math.round(.5f / p)) * p;
    }

    /** A thin frame that is brighter where the lamp is near. */
    static void edge(Canvas c, float x, float y, float w, float h, float base, float light) {
        float t = line(c);
        int n = Math.max(1, Math.round(w / 10));
        for (int i = 0; i < n; i++) {
            float a = x + w * i / n, b = x + w * (i + 1) / n;
            int tl = white(base + light * near(a, y)), tr = white(base + light * near(b, y));
            int bl = white(base + light * near(a, y + h)), br = white(base + light * near(b, y + h));
            c.quad(a, y, b, y + t, tl, tr, tl, tr);
            c.quad(a, y + h - t, b, y + h, bl, br, bl, br);
        }
        int m = Math.max(1, Math.round(h / 10));
        for (int i = 0; i < m; i++) {
            float a = y + t + (h - 2 * t) * i / m, b = y + t + (h - 2 * t) * (i + 1) / m;
            int lt = white(base + light * near(x, a)), lb = white(base + light * near(x, b));
            int rt = white(base + light * near(x + w, a)), rb = white(base + light * near(x + w, b));
            c.quad(x, a, x + t, b, lt, lt, lb, lb);
            c.quad(x + w - t, a, x + w, b, rt, rt, rb, rb);
        }
    }

    static void text(Canvas c, String s, float x, float y, float scale, float alpha, float glow) {
        if (s.isEmpty() || alpha < .02f) return;
        if (glow > .02f) {
            float p = Math.max(c.pixel(), .5f), q = p * .7f;
            int g = white(.06f * glow * alpha);
            c.text(s, x - p, y, scale, g);
            c.text(s, x + p, y, scale, g);
            c.text(s, x, y - p, scale, g);
            c.text(s, x, y + p, scale, g);
            c.text(s, x - q, y - q, scale, g);
            c.text(s, x + q, y - q, scale, g);
            c.text(s, x - q, y + q, scale, g);
            c.text(s, x + q, y + q, scale, g);
        }
        c.text(s, x, y, scale, white(alpha));
    }

    /** The largest scale at which the text fits, not below three quarters. */
    static float fit(Canvas c, String s, float room) {
        int w = c.width(s);
        return w <= room ? 1 : Math.max(.75f, room / w);
    }

    static String cut(Canvas c, String words, float room) {
        String s = Say.t(words);
        if (c.width(s) <= room) return s;
        int n = s.length();
        while (n > 1 && c.width(s.substring(0, n) + "...") > room) n--;
        return s.substring(0, n) + "...";
    }

    static void label(Canvas c, String s, float x, float y, float room, float alpha, float glow) {
        float k = fit(c, s, room);
        text(c, k > .75f ? s : cut(c, s, room / k), x, y + 4 * (1 - k), k, alpha, glow);
    }

    // ---- the performance overlay, over the world

    public static final int BARS = 64, OVERLAY_W = 144, OVERLAY_H = 101;
    private static final int PAD = 8;
    private static final float GRAPH_TOP = 27, GRAPH_END = 45;

    /** What the overlay shows. The texts are made when their numbers change, not for every picture. */
    public static final class Overlay {
        public String fps = "", low = "", frame = "", cpu = "", thread = "", share = "", gpu = "", memory = "";
        /** The part of the memory in use, 0 to 1. */
        public float used;
        /** Frame times as parts of the graph's height, the newest first. 0: nothing measured. */
        public final float[] bars = new float[BARS];
        /** Those far above the usual frame light up. */
        public final boolean[] slow = new boolean[BARS];
    }

    /** Rectangles first, texts last: two batches for the graphics card however much is shown. */
    public static void overlay(Canvas c, Overlay o) {
        float w = OVERLAY_W, h = OVERLAY_H, r = w - PAD, t = line(c);
        box(c, 0, 0, w, h, ink(.80f));
        // the edges catch light from the upper left
        int bright = white(.62f), mid = white(.22f), dark = white(.10f);
        c.quad(0, 0, w, t, bright, dark, bright, dark);
        c.quad(0, t, t, h - t, bright, bright, dark, dark);
        c.quad(0, h - t, w, h, dark, mid, dark, mid);
        c.quad(w - t, t, w, h - t, dark, dark, mid, mid);
        box(c, PAD, GRAPH_END, r, GRAPH_END + t, white(.28f));
        int top = white(.72f), foot = white(.16f), full = white(1), low = white(.55f), clear = white(0);
        for (int i = 0; i < BARS; i++) {
            if (o.bars[i] <= 0) continue;
            float x1 = r - 2 * i, x0 = x1 - 2 + Math.min(1, t), y = GRAPH_END - Math.max(t, Math.min(1, o.bars[i]) * (GRAPH_END - GRAPH_TOP));
            if (o.slow[i]) {
                c.quad(x0 - 3, y, x0, GRAPH_END, clear, white(.26f), clear, white(.08f));
                c.quad(x1, y, x1 + 3, GRAPH_END, white(.26f), clear, white(.08f), clear);
                c.quad(x0, y, x1, GRAPH_END, full, full, low, low);
            } else {
                c.quad(x0, y, x1, GRAPH_END, top, top, foot, foot);
            }
        }
        float at = PAD + (r - PAD) * Math.max(0, Math.min(1, o.used)), y = h - 8;
        box(c, PAD, y, r, y + 2, white(.14f));
        if (at > PAD) {
            halo(c, at - 1, y, at, y + 2, 5, .30f);
            c.quad(PAD, y, at, y + 2, white(.45f), full, white(.45f), full);
        }
        text(c, o.fps, PAD, 7, 2, TEXT, 1);
        float unit = PAD + c.width(o.fps) * 2 + 2, free = unit + c.width("FPS") + 5;
        text(c, "FPS", unit, 14, 1, QUIET, 0);
        corner(c, o.low, r, 5, free, TEXT);
        corner(c, o.frame, r, 14, free, QUIET);
        row(c, "CPU", o.cpu, 51, r, QUIET, TEXT);
        row(c, o.thread, o.share, 61, r, .46f, QUIET);
        row(c, "GPU", o.gpu, 71, r, QUIET, TEXT);
        row(c, "Memory", o.memory, 81, r, QUIET, TEXT);
    }

    private static void corner(Canvas c, String s, float right, float y, float free, float alpha) {
        float x = right - c.width(s);
        if (x >= free) text(c, s, x, y, 1, alpha, 0);
    }

    private static void row(Canvas c, String name, String value, float y, float right, float quiet, float loud) {
        float x = right - c.width(value);
        label(c, name, PAD, y, x - PAD - 5, quiet, 0);
        text(c, value, x, y, 1, loud, 0);
    }

    // ---- the room

    /** The dark behind everything. */
    public static void room(Canvas c, int w, int h) {
        c.quad(0, 0, w, h * .5f, ink(.9f), ink(.9f), ink(.76f), ink(.76f));
        c.quad(0, h * .5f, w, h, ink(.76f), ink(.76f), ink(.92f), ink(.92f));
    }

    private static double frac(double v) {
        return v - Math.floor(v);
    }

    /** A line of light that fades towards both ends: between header, list and footer. */
    public static void rule(Canvas c, float x, float y, float w) {
        float t = line(c);
        int n = 24;
        for (int i = 0; i < n; i++) {
            float a = x + w * i / n, b = x + w * (i + 1) / n;
            int l = white((float) Math.sin(Math.PI * i / n) * .3f + .6f * near(a, y)), r = white((float) Math.sin(Math.PI * (i + 1) / n) * .3f + .6f * near(b, y));
            c.quad(a, y, b, y + t, l, r, l, r);
        }
    }

    /** The name of the screen, in the middle of its place. {@code waits}: it says what waits for a restart. */
    public static void title(Canvas c, String s, float x, float y, float w, float h, boolean waits) {
        float k = fit(c, s, w - 2), a = waits ? .85f : 1;
        text(c, s, x + (w - c.width(s) * k) / 2, y + (h - 8) / 2 + 4 * (1 - k), k, a, 1);
    }

    /** The scroll bar: a hairline with a bright piece on it. */
    public static void scroller(Canvas c, float x, float y, float h, float at, float size) {
        float t = line(c), m = x + 2.5f;
        box(c, m, y + 2, m + t, y + h - 2, white(.13f));
        float a = .6f + .4f * near(m, at + size / 2);
        halo(c, m - t / 2, at + 2, m + t * 1.5f, at + size - 2, 5, .3f * a);
        box(c, m - t / 2, at + 2, m + t * 1.5f, at + size - 2, white(a));
    }

    /** The frame of the explanation that comes with the pointer. */
    public static void panel(Canvas c, float x, float y, float w, float h) {
        box(c, x, y, x + w, y + h, ink(1));
        edge(c, x, y, w, h, .6f, .4f);
    }

    /** The search field. */
    public static void field(Canvas c, State s, float x, float y, float w, float h, boolean focused) {
        settle(s, false, focused, 0);
        box(c, x, y, x + w, y + h, ink(.7f));
        edge(c, x, y, w, h, .2f + .55f * s.hover, .7f);
    }

    /** A heading: a small lamp, its name, and a line that runs out. */
    public static void heading(Canvas c, String name, float x, float y, float w) {
        float m = y + 10;
        halo(c, x + 2, m - 1.5f, x + 5, m + 1.5f, 6, .4f);
        box(c, x + 2, m - 1.5f, x + 5, m + 1.5f, white(1));
        text(c, name, x + 10, y + 6, 1, 1, .8f);
        float from = x + 16 + c.width(name), t = line(c);
        int n = 12;
        for (int i = 0; i < n && from < x + w; i++) {
            float a = from + (x + w - from) * i / n, b = from + (x + w - from) * (i + 1) / n;
            int l = white(.42f * (1 - (float) i / n) + .5f * near(a, m)), r = white(.42f * (1 - (i + 1f) / n) + .5f * near(b, m));
            c.quad(a, m, b, m + t, l, r, l, r);
        }
    }

    // ---- controls

    /** The light inside: from the middle to the edges, and back, in seconds. */
    private static final float OPENS = .46f, CLOSES = .24f;

    /** Hover is there or not. A switch and the lamps of a choice take a twentieth of a second, which the eye reads as one step. */
    static void settle(State s, boolean on, boolean hot, float at) {
        if (s.fresh) {
            s.fresh = false;
            s.on = on ? 1 : 0;
            s.at = at;
            s.seen = System.nanoTime();
        }
        long now = System.nanoTime();
        float dt = (now - s.seen) / 1e9f;   // after a while out of sight it is where it belongs
        s.seen = now;
        s.hover = hot ? 1 : 0;
        if (hot != s.opens) {   // turned round half way: it goes on from what is seen
            float e = eased(s.run, s.opens);
            s.run = hot ? 1 - (float) Math.pow(1 - e, 1 / 2.2) : .5f - (float) Math.sin(Math.asin(1 - 2 * e) / 3);
            s.opens = hot;
        }
        s.run = Old.clamp(s.run + (hot ? dt / OPENS : -dt / CLOSES), 0, 1);
        s.on = go(s.on, on ? 1 : 0, 70 * dt);
        s.at = go(s.at, at, 70 * dt);
        if (hot) s.ran += dt;
        run = s.ran;
    }

    /** For whoever draws a control of its own: the pointer is on it or not. */
    public static void touch(State s, boolean hot) {
        settle(s, false, hot, 0);
    }

    /** Nothing any more; the shader pack screens of 0.4.4 still ask for it. */
    @Deprecated
    public static void dots(Canvas c, State s, float x, float y, float w, float h) {
    }

    /** Quick at first and settling when it opens, gentle at both ends when it closes. */
    static float eased(float t, boolean opens) {
        return opens ? 1 - (float) Math.pow(1 - t, 2.2) : t * t * (3 - 2 * t);
    }

    /** The light inside a chosen control: it comes from the middle and stays. {@link #touch} comes first. */
    public static void ripple(Canvas c, State s, float x, float y, float w, float h) {
        GlowSquares.draw(c, x, y, w, h, s.run > 0 ? eased(s.run, s.opens) : 0);
    }

    /** The place a control stands on. {@code bare}: rows of a long list have only a line below them until the lamp comes near. */
    private static void plate(Canvas c, State s, float x, float y, float w, float h, boolean active, boolean bare) {
        float v = s.hover;
        c.quad(x, y, x + w, y + h, ink(.62f), ink(.62f), ink(.62f), ink(.62f));
        ripple(c, s, x, y, w, h);
        edge(c, x, y, w, h, (bare ? .05f : active ? .17f : .09f) + .6f * v, active ? bare ? .4f : .75f : .25f);
        if (v > .02f) {   // four corners around what the pointer is over
            float o = 2, l = 5, t = Math.max(line(c), 1);
            int k = white(v);
            box(c, x - o, y - o, x - o + l, y - o + t, k);
            box(c, x - o, y - o, x - o + t, y - o + l, k);
            box(c, x + w + o - l, y - o, x + w + o, y - o + t, k);
            box(c, x + w + o - t, y - o, x + w + o, y - o + l, k);
            box(c, x - o, y + h + o - t, x - o + l, y + h + o, k);
            box(c, x - o, y + h + o - l, x - o + t, y + h + o, k);
            box(c, x + w + o - l, y + h + o - t, x + w + o, y + h + o, k);
            box(c, x + w + o - t, y + h + o - l, x + w + o, y + h + o, k);
        }
    }

    /** A plain button without its words: for whoever writes on it, in white. */
    public static void plain(Canvas c, State s, float x, float y, float w, float h, boolean active, boolean hot) {
        settle(s, false, hot && active, 0);
        plate(c, s, x, y, w, h, active, false);
    }

    /** A plain button. */
    public static void button(Canvas c, State s, float x, float y, float w, float h, String name, boolean active, boolean hot) {
        plain(c, s, x, y, w, h, active, hot);
        if (name.isEmpty()) return;
        float k = fit(c, name, w - 8), tx = x + (w - c.width(name) * k) / 2, ty = y + (h - 8) / 2 + 4 * (1 - k);
        text(c, name, tx, ty, k, active ? TEXT : OFF, .5f);
    }

    /** A switch: a sign that lights up and a lamp that slides. */
    public static void toggle(Canvas c, State s, float x, float y, float w, float h, String name, String sign, boolean on, boolean active, boolean hot, boolean bare) {
        settle(s, on, hot && active, 0);
        plate(c, s, x, y, w, h, active, bare);
        float dim = active ? 1 : .45f, left = x + 6;
        if (sign != null) {
            sign(c, sign, x + 6, y + (h - 11) / 2, (.3f + .7f * s.on) * dim, s.on * dim, s);
            left += 16;
        }
        float bw = 17, bh = 8, bx = x + w - bw - 6, by = y + (h - bh) / 2, t = line(c);
        label(c, name, left, y + (h - 8) / 2, bx - left - 5, (QUIET + (TEXT - QUIET) * Math.max(s.on, s.hover)) * dim, .7f * s.on * dim);
        box(c, bx, by, bx + bw, by + bh, ink(.9f));
        float f = s.on, kw = 6, kx = bx + 1 + (bw - 2 - kw) * f;
        c.quad(bx, by, kx + kw, by + bh, white(0), white(.55f * f * dim), white(0), white(.55f * f * dim));
        edge(c, bx, by, bw, bh, (.3f + .45f * f) * dim, .35f);
        halo(c, kx, by + 1, kx + kw, by + bh - 1, 7, .55f * f * dim);
        box(c, kx, by + 1, kx + kw, by + bh - 1, white((.32f + .68f * f) * dim));
        if (f < .5f) box(c, kx + t, by + 1 + t, kx + kw - t, by + bh - 1 - t, ink(.9f * (1 - 2 * f)));
    }

    /** One of several: its value, and under it a lamp for every choice there is. */
    public static void choice(Canvas c, State s, float x, float y, float w, float h, String name, String value, String sign, int index, int count, boolean active, boolean hot, boolean bare) {
        if (s.index != index) {
            s.index = index;
        }
        settle(s, true, hot && active, index);
        plate(c, s, x, y, w, h, active, bare);
        float dim = active ? 1 : .45f, left = x + 6, right = x + w - 6;
        int vw = c.width(value), nw = c.width(name);
        if (sign != null && nw + vw + 16 + 6 <= right - left) {
            sign(c, sign, x + 6, y + (h - 11) / 2, dim, .8f * dim, s);
            left += 16;
        }
        boolean lamps = count > 1 && count <= 12;
        float ty = y + (h - 8) / 2 - (lamps ? 1.5f : 0), k = 1;
        if (nw + vw + 6 > right - left) k = Math.max(.75f, (right - left - 6) / (nw + vw));
        float vx = right - vw * k;
        label(c, name, left, ty, vx - left - 4, (QUIET + (TEXT - QUIET) * s.hover) * dim, 0);
        text(c, value, vx, ty + 4 * (1 - k), k, dim, .8f);
        if (!lamps) return;
        float pw = count > 6 ? 3 : 5, gap = 2, total = count * pw + (count - 1) * gap, px = right - total, py = y + h - 5;
        for (int i = 0; i < count; i++) {
            float l = Math.max(0, 1 - Math.abs(s.at - i)), a = px + i * (pw + gap);
            if (l > 0) halo(c, a, py, a + pw, py + 1.5f, 5, .5f * l * dim);
            box(c, a, py, a + pw, py + 1.5f, white((.18f + .82f * l + .3f * near(a, py)) * dim));
        }
    }

    /** A group of the Advanced page: one stroke for every feature in it, bright when it is on. */
    public static void group(Canvas c, State s, float x, float y, float w, float h, String name, String sign, int on, int total, boolean open, boolean hot) {
        settle(s, open, hot, 0);
        plate(c, s, x, y, w, h, true, false);
        float left = x + 6;
        if (sign != null) {
            sign(c, sign, x + 6, y + (h - 11) / 2, .7f + .3f * Math.max(s.on, s.hover), Math.max(s.on, s.hover), s);
            left += 16;
        }
        text(c, name, left, y + (h - 8) / 2, 1, .8f + .2f * Math.max(s.on, s.hover), Math.max(s.on, s.hover));
        float px = x + w - 13, m = y + h / 2, t = 1;
        halo(c, px, m, px + 7, m, 6, .3f * Math.max(s.on, s.hover));
        box(c, px, m - t / 2, px + 7, m + t / 2, white(1));
        float r = 3.5f * (1 - s.on);
        box(c, px + 3.5f - t / 2, m - r, px + 3.5f + t / 2, m + r, white(1));
        if (total <= 0) return;
        float room = Math.min(120, x + w - 24 - left - c.width(name) - 10), step = Math.min(3, room / total), x0 = px - 9 - step * total;
        for (int i = 0; i < total; i++) {
            float a = x0 + i * step;
            boolean lit = i < on;
            box(c, a, m - (lit ? 3 : 1.5f), a + step * .5f, m + (lit ? 3 : 1.5f), white(lit ? .62f + .25f * s.hover : .16f));
        }
    }

    /** A page of the settings, with a bar of light under the open one. */
    public static void tab(Canvas c, State s, float x, float y, float w, String name, boolean selected, boolean hot) {
        settle(s, selected, hot && !selected, 0);
        float v = Math.max(s.on, s.hover), t = line(c), b = y + 19;
        for (int i = 0; i < 6; i++) {
            float a = x + w * i / 6, e = x + w * (i + 1) / 6;
            int l = white(.13f + .6f * near(a, b)), r = white(.13f + .6f * near(e, b));
            c.quad(a, b, e, b + t, l, r, l, r);
        }
        float k = fit(c, name, w - 4);
        text(c, name, x + (w - c.width(name) * k) / 2, y + 6, k, .55f + .45f * v, s.on);
        if (!selected) return;
        halo(c, x + 6, b - .5f, x + w - 6, b + 1, 8, .5f);
        c.quad(x, b - .5f, x + 6, b + 1, white(0), white(1), white(0), white(1));
        box(c, x + 6, b - .5f, x + w - 6, b + 1, white(1));
        c.quad(x + w - 6, b - .5f, x + w, b + 1, white(1), white(0), white(1), white(0));
        c.quad(x, b - 15, x + w, b, white(0), white(0), white(.1f), white(.1f));
    }

    /** A page behind a small button that shows only its sign. */
    public static void sign(Canvas c, State s, float x, float y, float w, float h, String sign, boolean chosen, boolean hot) {
        settle(s, chosen, hot && !chosen, 0);
        plate(c, s, x, y, w, h, true, false);
        float on = s.on;
        if (on > .01f) {
            c.quad(x, y, x + w, y + h, white(.03f * on), white(.03f * on), white(.2f * on), white(.2f * on));
            edge(c, x, y, w, h, .75f * on, 0);
            halo(c, x + 3, y + h - 1.5f, x + w - 3, y + h, 7, .5f * on);
            box(c, x, y + h - 1.5f, x + w, y + h, white(on));
        }
        sign(c, sign, x + (w - 11) / 2, y + (h - 11) / 2, QUIET + (TEXT - QUIET) * Math.max(on, s.hover), on, s);
    }

    /** One of the few large buttons, with its sign above the words where there is room for it. The chosen one stands in the light of an open page. */
    public static void goal(Canvas c, State s, float x, float y, float w, float h, String name, String sign, float k, boolean chosen, boolean hot) {
        settle(s, chosen, hot, 0);
        plate(c, s, x, y, w, h, true, false);
        boolean high = sign != null && h >= 34;
        float on = s.on, left = x + (w - c.width(name) * k) / 2, middle = high ? y + h - 11.5f : y + h / 2;
        if (on > .01f) {
            c.quad(x, y, x + w, y + h, white(.03f * on), white(.03f * on), white(.2f * on), white(.2f * on));
            edge(c, x, y, w, h, .75f * on, 0);
            halo(c, x + 8, y + h - 2, x + w - 8, y + h, 9, .55f * on);
            box(c, x, y + h - 2, x + w, y + h, white(on));
        }
        float light = QUIET + (TEXT - QUIET) * Math.max(on, s.hover);
        if (high) sign(c, sign, Math.round(x + (w - 11) / 2), y + 8, light, on, s);
        text(c, name, left, middle - 4 * k + .5f, k, light, .3f + .6f * on);
    }

    // ---- the lock at the end of a row

    /** How long the light of a lock lasts that has just closed, in seconds. */
    private static final float FLASH = .55f;

    /**
     * Under Best Graphics every setting it adjusts has a lock behind it, in a small place of its own. Open and dim: it is adjusted. Closed and lit: it stays as the player has set it.
     * It closes with a short light that runs over its place.
     */
    public static void lock(Canvas c, State s, float x, float y, float w, float h, boolean shut, boolean hot) {
        boolean first = s.fresh;
        float dt = (System.nanoTime() - s.seen) / 1e9f;
        settle(s, shut, hot, 0);
        if (first) s.shut = shut;
        s.flash = shut && !s.shut ? 1 : Math.max(0, s.flash - Math.min(dt, .1f) / FLASH);
        s.shut = shut;
        plate(c, s, x, y, w, h, true, false);
        float on = s.on, f = s.flash * s.flash;
        if (on > .01f) {
            c.quad(x, y, x + w, y + h, white((.02f + .5f * f) * on), white((.02f + .5f * f) * on), white((.13f + .6f * f) * on), white((.13f + .6f * f) * on));
            edge(c, x, y, w, h, (.45f + .5f * f) * on, 0);
        }
        float px = x + (w - 7) / 2, py = y + (h - 9) / 2;
        halo(c, px, py + 4, px + 7, py + 9, 7 + 7 * f, (.35f + .9f * f) * on);
        padlock(c, px, py, on, .36f + .44f * s.hover + (.64f - .44f * s.hover) * on);
    }

    /** The lock itself, 7 by 9. {@code shut} from 0 to 1: its bow comes down. */
    public static void padlock(Canvas c, float x, float y, float shut, float alpha) {
        float up = 2 * (1 - shut), top = y + 1 - up / 2;
        int a = white(alpha);
        box(c, x + 2, top, x + 5, top + 1, a);
        box(c, x + 1, top + 1, x + 2, y + 4, a);
        box(c, x + 5, top + 1, x + 6, top + 1.6f + (y + 2.4f - top) * shut, a);   // open, this end hangs in the air
        box(c, x, y + 4, x + 7, y + 9, a);
        box(c, x + 3, y + 5.5f, x + 4, y + 7.5f, ink(.9f));
    }

    /** One line in the middle of its row, quiet, with a lock before it where it is about locks. */
    public static void note(Canvas c, String s, float x, float y, float w, float h, int locks) {
        float left = x + 1;
        if (locks >= 0) {
            padlock(c, left, y + (h - 9) / 2 - .5f, locks > 0 ? 1 : 0, locks > 0 ? 1 : QUIET);
            left += 12;
        }
        label(c, s, left, y + (h - 8) / 2, x + w - left, locks > 0 ? .85f : QUIET, 0);
    }

    /** A small button that is only a word, with a line below it while the pointer is on it. */
    public static void word(Canvas c, State s, float x, float y, float w, float h, String name, boolean hot) {
        settle(s, false, hot, 0);
        float ty = y + (h - 8) / 2, tx = x + w - c.width(name), t = line(c);
        text(c, name, tx, ty, 1, QUIET + (TEXT - QUIET) * s.hover, .6f * s.hover);
        box(c, tx, ty + 9, x + w - 1, ty + 9 + t, white(.3f + .6f * s.hover));
    }

    // ---- sliders

    private static float now, dimmed;

    /** How bright a piece of the track is: {@code u} its place from 0 to 1, {@code step} its size. */
    private static float shine(float u, float step, float x, float y) {
        float on = Old.clamp((now - u) / Math.max(step, 1e-4f) + .5f, 0, 1);
        return ((.13f + .35f * near(x, y)) * (1 - on) + on * (.68f + .32f * (float) Math.exp(-Math.abs(now - u) * 5))) * dimmed;
    }

    /** A slider. {@code at} from 0 to 1. The words stand over a track that shows what the setting does. */
    public static void slider(Canvas c, State s, float x, float y, float w, float h, String name, String value, Track kind, float at, boolean active, boolean hot) {
        settle(s, false, hot && active, at);
        now = s.at;
        dimmed = active ? 1 : .4f;
        float v = s.hover;
        c.quad(x - 3, y - 2, x + w + 3, y + h + 1, ink(.35f), ink(.35f), ink(.55f), ink(.55f));
        if (v > .01f) {
            float o = 3, t = Math.max(line(c), 1);
            int k = white(v);
            box(c, x - o, y - 1, x - o + t, y + h, k);
            box(c, x + w + o - t, y - 1, x + w + o, y + h, k);
            box(c, x - o, y - 1, x - o + 3, y - 1 + t, k);
            box(c, x - o, y + h - t, x - o + 3, y + h, k);
            box(c, x + w + o - 3, y - 1, x + w + o, y - 1 + t, k);
            box(c, x + w + o - 3, y + h - t, x + w + o, y + h, k);
        }
        int nw = c.width(name), vw = c.width(value);
        if (nw + vw + 5 > w - 2 && value.indexOf(' ') > 0 && Character.isDigit(value.charAt(0))) {
            value = value.substring(0, value.indexOf(' '));
            vw = c.width(value);
        }
        float vk = value.isEmpty() ? 1 : Old.clamp((w - 6 - nw) / vw, .75f, 1), vx = x + w - 1 - vw * vk;
        label(c, name, x + 1, y, vx - x - 5, (.72f + .28f * v) * dimmed, 0);
        text(c, value, vx, y + 4 * (1 - vk), vk, dimmed, .5f + .5f * v);
        float x0 = x + 1, x1 = x + w - 1, y0 = y + 11, y1 = y + 19;
        float hx = x0 + (x1 - x0) * now, k = .85f * dimmed;
        halo(c, x0, y0 + 2.5f, hx, y1 - 2.5f, 9, (.1f + .08f * v) * dimmed);
        track(c, kind, x0, y0, x1, y1, v);
        halo(c, hx - .5f, y0, hx + .5f, y1, 9 + 3 * v, (.45f + .3f * v) * dimmed);
        box(c, hx - 1.5f, y0 - 1, hx + 1.5f, y1 + 1, ink(.75f));
        box(c, hx - .5f, y0 - 1.5f, hx + .5f, y1 + 1.5f, white(k + .2f * v));
    }

    private static void track(Canvas c, Track kind, float x0, float y0, float x1, float y1, float hover) {
        float w = x1 - x0, h = y1 - y0, m = (y0 + y1) / 2;
        switch (kind) {
            case CHUNKS: case TICKS: case FADE: {   // chunks that get smaller with the distance
                int n = Math.round(w / 6);
                for (int i = 0; i < n; i++) {
                    float u = (i + .5f) / n, s = kind == Track.FADE ? 3.5f : 4 - 2.7f * u, cx = x0 + w * u, a = shine(u, 1f / n, cx, m);
                    if (kind == Track.TICKS && u < now && hover > 0) a *= 1 - hover * (.5f - .5f * (float) Math.pow(.5 + .5 * Math.sin(run * 5 - i * .55), 2));
                    if (kind == Track.FADE && u < now && hover > 0) a *= 1 - hover * (1 - (float) Old.clamp((run * .5 % 1.6 - u) * 4, .15, 1));
                    box(c, cx - Math.min(s, 2.5f), m - s, cx + Math.min(s, 2.5f), m + s, white(a));
                    if (s > 2.6f) box(c, cx - 1.2f, m - s + 1.3f, cx + 1.2f, m + s - 1.3f, ink(.55f * a));
                }
                break;
            }
            case FRAMES: {   // strokes that stand closer and closer
                double u = 0;
                int i = 0;
                while (u < 1) {
                    float cx = x0 + w * (float) u, a = shine((float) u, .03f, cx, m);
                    if (u < now && hover > 0) a *= 1 - hover * (.18f - .38f * (float) Math.pow(.5 + .5 * Math.sin(run * 7 - u * 26), 3));
                    float s = 2 + 2 * (float) u;
                    box(c, cx, m - s, cx + .8f, m + s, white(a));
                    u += (6.5 - 4.9 * u) / w;
                    i++;
                }
                break;
            }
            case LIGHT: {
                int n = 24;
                for (int i = 0; i < n; i++) {
                    float a = (float) i / n, b = (i + 1f) / n, k = a < now ? 1 : .3f;
                    c.quad(x0 + w * a, m - 2.5f, x0 + w * b, m + 2.5f, white(a * a * k * dimmed), white(b * b * k * dimmed), white(a * a * k * dimmed), white(b * b * k * dimmed));
                }
                box(c, x0, m + 2.5f, x1, m + 3, white(.2f * dimmed));
                float hx = x0 + w * now;
                halo(c, hx, m, hx, m, 5 + 13 * now, .6f * now * dimmed);
                for (int i = 0; i < 4; i++) {   // the sun of the handle
                    double z = run * .5 + i * Math.PI / 2;
                    float r = 4 + 3 * now, px = hx + r * (float) Math.cos(z), py = m + r * .8f * (float) Math.sin(z);
                    box(c, px - .5f, py - .5f, px + .5f, py + .5f, white(now * dimmed));
                }
                break;
            }
            case DIM: {
                int n = 24;
                for (int i = 0; i < n; i++) {
                    float a = (float) i / n, b = (i + 1f) / n, k = a < now ? .9f : .35f, p = (1 - a) * (1 - a) * k * dimmed, q = (1 - b) * (1 - b) * k * dimmed;
                    c.quad(x0 + w * a, m - 2.5f, x0 + w * b, m + 2.5f, white(p), white(q), white(p), white(q));
                }
                box(c, x0, m + 2.5f, x1, m + 3, white(.2f * dimmed));
                break;
            }
            case FACES: {   // creepers on their way into the distance
                float cx = x0;
                while (cx < x1 - 2) {
                    float u = (cx - x0) / w, s = 8 - 4.6f * u, p = s / 8, a = shine(u + s / 2 / w, s / w, cx, m), top = m - s / 2;
                    box(c, cx, top, cx + s, top + s, white(a));
                    int k = ink(Math.min(1, a * 1.6f));
                    box(c, cx + p, top + 2 * p, cx + 3 * p, top + 4 * p, k);
                    box(c, cx + 5 * p, top + 2 * p, cx + 7 * p, top + 4 * p, k);
                    box(c, cx + 3 * p, top + 4 * p, cx + 5 * p, top + 7 * p, k);
                    box(c, cx + 2 * p, top + 5 * p, cx + 3 * p, top + 8 * p, k);
                    box(c, cx + 5 * p, top + 5 * p, cx + 6 * p, top + 8 * p, k);
                    cx += s + 2.2f - .9f * u;
                }
                break;
            }
            case MIPS: {   // the same picture at half the size, and half again
                box(c, x0, m - .25f, x1, m + .25f, white(.14f * dimmed));
                float hx = x0 + w * now;
                box(c, x0, m - .25f, hx, m + .25f, white(.6f * dimmed));
                for (int i = 0; i < 5; i++) {
                    float u = i / 4f, s = 8f / (1 + i * .75f), cx = Old.clamp(x0 + w * u, x0 + s / 2, x1 - s / 2), a = shine(u, .1f, cx, m);
                    int n = Math.max(1, 4 - i);
                    box(c, cx - s / 2, m - s / 2, cx + s / 2, m + s / 2, ink(1));
                    for (int p = 0; p < n; p++) for (int q = 0; q < n; q++) {
                        float k = s / n;
                        box(c, cx - s / 2 + p * k, m - s / 2 + q * k, cx - s / 2 + (p + 1) * k, m - s / 2 + (q + 1) * k, white(a * ((p + q & 1) == 0 ? 1 : .35f)));
                    }
                }
                break;
            }
            case BLEND: {   // hard borders on the left, none on the right
                int n = 18;
                for (int i = 0; i < n; i++) {
                    float u = (i + .5f) / n, cx = x0 + w * u, a = shine(u, 1f / n, cx, m), k = 1 - u;
                    float l = i % 2 == 0 ? 1 : 1 - .8f * k, r = i % 2 == 0 ? 1 - .8f * k * u : l + (1 - l) * u;
                    c.quad(x0 + w * i / n, m - 3, x0 + w * (i + 1) / n, m + 3, white(a * l), white(a * r), white(a * l), white(a * r));
                }
                break;
            }
            case WAVE: case SPIKES: {
                int n = Math.round(w / 1.5f);
                float before = 0;
                for (int i = 0; i < n; i++) {
                    float u = (i + .5f) / n, cx = x0 + w * u, a = shine(u, .02f, cx, m), amp = 3.6f * u;
                    float p = (float) (kind == Track.WAVE ? Math.sin(u * 42 - run * 3) : 2 * Math.abs(2 * frac(u * 11) - 1) - 1) * amp;
                    float lo = Math.min(p, before), hi = Math.max(p, before);
                    box(c, x0 + w * i / n, m + lo - .5f, x0 + w * (i + 1) / n, m + hi + .5f, white(a));
                    before = p;
                }
                break;
            }
            case SPEED: {   // streaks that get longer
                for (int r = 0; r < 3; r++) {
                    float cy = y0 + 1 + r * 3, cx = x0 - (float) ((run * (8 + 5 * r)) % 14);
                    int i = r;
                    while (cx < x1) {
                        float u = Math.max(0, (cx - x0) / w), len = 1.5f + 13 * u * (.6f + .4f * (i % 3) / 2f), a0 = Math.max(cx, x0), a1 = Math.min(cx + len, x1);
                        if (a1 > a0) {
                            float a = shine(u, .04f, cx, cy);
                            c.quad(a0, cy, a1, cy + .9f, white(a * .15f), white(a), white(a * .15f), white(a));
                        }
                        cx += len + 3.5f;
                        i++;
                    }
                }
                break;
            }
            case GLINT: case SHIMMER: {   // the light that runs over enchanted things
                float move = (float) (run * (kind == Track.SHIMMER ? 2 + 26 * now : 5) % 9);
                int rows = 8;
                for (float cx = x0 - 9 + move; cx < x1 + 1; cx += 9) for (int r = 0; r < rows; r++) {
                    float a0 = Math.max(cx + (rows - r) * .8f, x0), a1 = Math.min(cx + (rows - r) * .8f + 3.4f, x1);
                    if (a1 <= a0) continue;
                    float u = (a0 - x0) / w, a = shine(u, .03f, a0, m) * (kind == Track.GLINT ? .3f + .7f * u : .85f);
                    c.quad(a0, y0 + r, a1, y0 + r + 1, white(a * .25f), white(a), white(a * .25f), white(a));
                }
                box(c, x0, y1, x1, y1 + .3f, white(.16f * dimmed));
                break;
            }
            case BLUR: {   // strokes that lose their edges
                int n = 15;
                for (int i = 0; i < n; i++) {
                    float u = (i + .5f) / n, cx = x0 + w * u, a = shine(u, 1f / n, cx, m), core = 1.4f * (1 - u), soft = .3f + 4.4f * u;
                    float b = a * (1 - .35f * u);
                    box(c, cx - core, y0 + .5f, cx + core, y1 - .5f, white(b));
                    c.quad(cx - core - soft, y0 + .5f, cx - core, y1 - .5f, white(0), white(b), white(0), white(b));
                    c.quad(cx + core, y0 + .5f, cx + core + soft, y1 - .5f, white(b), white(0), white(b), white(0));
                }
                break;
            }
            case PIXELS: {   // coarse squares on the left, fine ones on the right
                float cx = x0;
                while (cx < x1 - 1) {
                    float u = (cx - x0) / w, s = u < .34f ? 4 : u < .67f ? 2 : 1;
                    float e = Math.min(cx + 4, x1);
                    for (float px = cx; px < e - .01f; px += s) for (float py = y0; py < y1 - .01f; py += s) {
                        if ((Math.round((px - x0) / s) + Math.round((py - y0) / s) & 1) == 0) box(c, px, py, Math.min(px + s, e), py + s, white(shine(u, .03f, px, py) * .9f));
                    }
                    cx += 4;
                }
                break;
            }
            case STEPS: {
                int n = 14;
                for (int i = 0; i < n; i++) {
                    float u = (i + .5f) / n, a = shine(u, 1f / n, x0 + w * u, m), s = 1.5f + (h - 1.5f) * (i + 1) / n;
                    box(c, x0 + w * i / n, y1 - s, x0 + w * (i + 1) / n - 1.5f, y1, white(a));
                }
                break;
            }
            case CLOUDS: {
                float move = (float) (run * 2 % 14);
                for (float cx = x0 - 14 + move; cx < x1; cx += 14) {
                    cloud(c, cx, m - 2.5f, 1, x0, x1, w);
                }
                box(c, x0, y1 - .5f, x1, y1, white(.16f * dimmed));
                break;
            }
            case RAIN: {
                int n = Math.round(w / 4);
                for (int i = 0; i < n; i++) {
                    float u = (i + .5f) / n, cx = x0 + w * u, a = shine(u, 1f / n, cx, m), q = (float) ((run * 9 + i * 3.7) % 8);
                    c.quad(cx, y0 + Math.max(0, q - 3), cx + .8f, y0 + q, white(a * .2f), white(a * .2f), white(a), white(a));
                    box(c, cx - .8f, y1 - .4f, cx + 1.6f, y1, white(a * .5f));
                }
                break;
            }
            default: {
                float hx = x0 + w * now;
                box(c, x0, m - .5f, x1, m + .5f, white(.16f * dimmed));
                halo(c, x0, m - .5f, hx, m + .5f, 5, .22f * dimmed);
                c.quad(x0, m - .5f, hx, m + .5f, white(.35f * dimmed), white(dimmed), white(.35f * dimmed), white(dimmed));
                break;
            }
        }
    }

    private static void cloud(Canvas c, float x, float y, float p, float x0, float x1, float w) {
        float u = Old.clamp((x + 5 - x0) / w, 0, 1), a = shine(u, .06f, x, y);
        part(c, x + 3 * p, y, x + 7 * p, y + p, x0, x1, a);
        part(c, x + p, y + p, x + 9 * p, y + 3 * p, x0, x1, a);
        part(c, x, y + 3 * p, x + 11 * p, y + 5 * p, x0, x1, a);
    }

    private static void part(Canvas c, float a0, float y0, float a1, float y1, float x0, float x1, float a) {
        box(c, Math.max(a0, x0), y0, Math.min(a1, x1), y1, white(a));
    }

    // ---- signs: 11 by 11, '#' lit, 'o' half lit

    static void sign(Canvas c, String name, float x, float y, float alpha, float glow, State s) {
        String[] rows = SIGNS.get(name);
        if (rows == null) return;
        float v = s.hover;
        if (glow > .02f) halo(c, x + 3, y + 3, x + 8, y + 8, 9, .2f * glow);
        float drift;
        switch (name) {
            case "cloud": drift = 1.2f * (float) Math.sin(run * 1.1) * v; break;
            case "sync": drift = 0; break;
            default: drift = 0; break;
        }
        float bob = name.equals("bob") ? (float) Math.abs(Math.sin(run * 4)) * -1.4f * Math.max(v, .5f * s.on) : 0;
        for (int r = 0; r < rows.length; r++) {
            String row = rows[r];
            for (int i = 0; i < row.length(); ) {
                char k = row.charAt(i);
                int e = i + 1;
                while (e < row.length() && row.charAt(e) == k) e++;
                if (k != '.') {
                    float a = alpha * (k == 'o' ? .45f : 1);
                    if (v > .02f) {   // a glint runs over the sign the pointer is on
                        double z = frac(run * .7) * 30 - 6 - (i + r * .8);
                        a = Math.min(1, a + .5f * v * (float) Math.exp(-z * z / 5));
                    }
                    if (name.equals("sparks") && s.on > .3f) a *= (float) (.62 + .38 * Math.sin(run * 3 + i * 1.7 + r * 2.3));
                    float top = y + r + bob, bottom = top + 1;
                    if (name.equals("bars") && s.on > .3f && k == '#') top -= (float) (.8 + .8 * Math.sin(run * 4 + i)) * (r > 0 && rows[r - 1].charAt(i) == '.' ? 1 : 0);
                    box(c, x + i + drift, top, x + e + drift, bottom, white(a));
                }
                i = e;
            }
        }
    }

    private static final Map<String, String[]> SIGNS = GlowSigns.ALL;
}
