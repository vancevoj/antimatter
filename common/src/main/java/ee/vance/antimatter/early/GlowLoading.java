package ee.vance.antimatter.early;

/**
 * The picture while the game loads: columns of small signs fall behind the Antimatter star, and the columns that pass it write the star, square
 * by square, as far as loading has come. Below it a thin bar. Only rectangles, so nothing has to be loaded or found for it, and the window
 * before the game and every version of the game draw the same. One for each loading screen. Render thread.
 */
public final class GlowLoading {
    /** The logo, 17 by 17 squares. */
    private static final String[] STAR = {
            "........#........",
            "........#........",
            "........#........",
            ".......###.......",
            "....#..###..#....",
            ".....#######.....",
            ".....#######.....",
            "...###########...",
            "#################",
            "...###########...",
            ".....#######.....",
            ".....#######.....",
            "....#..###..#....",
            ".......###.......",
            "........#........",
            "........#........",
            "........#........"};
    private static final int SIDE = STAR.length;
    /** The signs, 5 by 5 points each. */
    private static final String[] SIGNS = {
            ".###. #...# #...# #...# .###.", "..#.. .##.. ..#.. ..#.. .###.", "####. ....# .###. #.... #####", "####. ....# .###. ....# ####.",
            "#..#. #..#. ##### ...#. ...#.", "##### #.... ####. ....# ####.", ".###. #.... ####. #...# .###.", "##### ....# ...#. ..#.. ..#..",
            "##### ....# ..##. ..#.. .#...", "...#. ..#.. .##.. #.#.. ..#..", "..#.. ##### #...# ...#. ..#..", ".#... ##### .#..# .#... ..##.",
            "##### ....# ....# ....# #####", ".#.#. ##### .#.#. ...#. ..#..", "##... ....# ##..# ...#. ###..", "..#.. ##### ..#.. .#... #....",
            "#.#.# #.#.# ....# ...#. .##..", ".###. ..... ##### ..#.. .#...", "#.... #.... ###.. #..#. #....", "....# .#.#. ..#.. .#.#. #....",
            "##### .#... ##### .#... ..###", "#...# #...# #...# ...#. .##..", "..... .###. ..... ##### .....", "#.#.. ##### #.#.. #..#. #....",
            ".#.#. #.#.. ..#.. ..#.# .#.#.", "##### #...# #.#.# #...# #####", "..#.. .#.#. #...# .#.#. ..#..", "#.... .#... ..#.. .#... #####",
            "###.. ..#.. ..### ..#.. ###..", "#...# ##.## #.#.# #...# #...#", "..### ..#.. ###.. #.... #####", ".#.#. ..#.. ##### ..#.. .#.#."};
    /** Every sign as rectangles of points: left, top, right, bottom. */
    private static final byte[][] BOXES = new byte[SIGNS.length][];
    private static final int DIM = 0xB9C1CE, BRIGHT = 0xFFFFFF;

    static {
        for (int i = 0; i < SIGNS.length; i++) BOXES[i] = boxes(SIGNS[i].split(" "));
    }

    private final long start = System.nanoTime();
    private final float[] litAt = new float[SIDE * SIDE];
    private float shown, last;

    /** The next picture. {@code progress}: 0 to 1, as loading has it; {@code alpha}: of everything but the black behind it; {@code calm}: nothing flickers. */
    public void draw(Glow.Canvas c, float width, float height, float progress, float alpha, boolean calm) {
        picture(c, width, height, progress, alpha, (System.nanoTime() - start) / 1e9f, calm);
    }

    /** How far the bar is. */
    public float shown() {
        return shown;
    }

    void picture(Glow.Canvas c, float width, float height, float progress, float alpha, float time, boolean calm) {
        float to = ee.vance.antimatter.plain.Old.clamp(progress, 0, 1);
        shown = Math.max(shown, to - (to - shown) * (float) Math.exp(-(time - last) / .12f));
        if (to >= 1 && shown > .995f) shown = 1;
        last = time;
        float u = c.pixel();   // everything below is in whole pixels of the window
        int w = Math.round(width / u), h = Math.round(height / u);
        float room = Math.min(h, w * 1.7f);
        int cell = Math.max(5, Math.round(room * .317f / SIDE)), dot = Math.max(1, cell / 6), gap = (cell - 5 * dot) / 2;
        int small = Math.max(5, Math.round(room * .014f));   // a square of the rain
        int left = w / 2 - cell / 2 - SIDE / 2 * cell, top = Math.round(h * .455f) - cell / 2 - SIDE / 2 * cell;
        float in = Math.min(1, .35f + time * 3) * alpha;

        glow(c, u, w / 2f, top + SIDE * cell / 2f, cell, alpha * (.10f + .90f * shown));
        rain(c, u, w, h, small, left, cell, top, time, in * .8f, .36f, true, calm);
        rain(c, u, w, h, small * 2, left, cell, top, time, in * .55f, .17f, false, calm);
        star(c, u, cell, dot, gap, left, top, time, alpha, calm);
        bar(c, u, cell, w / 2, top + SIDE * cell + Math.round(cell * 3.4f), alpha);
    }

    // ---- the light around the star

    private static final int RINGS = 7;
    private static final float[] REACH = {0, 1.5f, 3f, 5f, 7.5f, 11f, 16f, 24}, LIGHT = {.50f, .46f, .38f, .270f, .150f, .066f, .020f, 0};

    private static void glow(Glow.Canvas c, float u, float x, float y, int cell, float a) {
        int n = RINGS * 2;
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) {
            float x0 = at(i), x1 = at(i + 1), y0 = at(j), y1 = at(j + 1);
            int tl = snow(a * light(x0, y0)), tr = snow(a * light(x1, y0)), bl = snow(a * light(x0, y1)), br = snow(a * light(x1, y1));
            if ((tl | tr | bl | br) >>> 24 != 0) c.quad((x + x0 * cell) * u, (y + y0 * cell) * u, (x + x1 * cell) * u, (y + y1 * cell) * u, tl, tr, bl, br);
        }
    }

    private static float at(int i) {
        return i < RINGS ? -REACH[RINGS - i] : REACH[i - RINGS];
    }

    private static float light(float x, float y) {
        float r = (float) Math.sqrt(x * x + y * y);
        for (int i = 1; i <= RINGS; i++) if (r < REACH[i]) return LIGHT[i - 1] + (LIGHT[i] - LIGHT[i - 1]) * (r - REACH[i - 1]) / (REACH[i] - REACH[i - 1]);
        return 0;
    }

    // ---- the signs

    /** One layer: small signs far away, or large ones, fewer of them, close by. Its squares are counted from the corner of the star, which has squares of {@code star}. */
    private void rain(Glow.Canvas c, float u, int w, int h, int cell, int left, int star, int top, float time, float a, float many, boolean far, boolean calm) {
        int dot = Math.max(1, cell / 6), gap = (cell - 5 * dot) / 2, seed = far ? 0 : 500;
        int first = -(left + cell - 1) / cell, end = (w - left + cell - 1) / cell, up = -(top + cell - 1) / cell, rows = (h - top + cell - 1) / cell - up;
        float middle = SIDE * star / 2f;
        for (int x = first; x < end; x++) {
            if (far && x * cell > -cell && x * cell < SIDE * star) continue;   // there others write the star
            float speed = (far ? 6 : 4.5f) + 6 * chance(x, seed + 1, 0);
            int length = (far ? 9 : 5) + (int) ((far ? 12 : 7) * chance(x, seed + 2, 0)), round = rows + length + 3;
            float way = time * speed + chance(x, seed + 3, 0) * round * 8;
            int turn = (int) (way / round);
            if (chance(x, seed + 4, turn) > many) continue;
            float own = .45f + .55f * chance(x, seed + 5, turn);
            int head = (int) (way - turn * round);
            for (int d = 0; d < length; d++) {
                int y = head - d;
                if (y < 0 || y >= rows) continue;
                float dx = ((x + .5f) * cell - middle) / star, dy = ((y + up + .5f) * cell - middle) / star;
                float off = ee.vance.antimatter.plain.Old.clamp(((float) Math.sqrt(dx * dx + dy * dy) - 9) / 7, 0, 1), k = d == 0 ? .95f : .62f * (1 - (float) d / length);   // the star stays the brightest
                sign(c, u, left + x * cell + gap, top + (y + up) * cell + gap, dot, which(x + seed, y, turn, time, calm), argb(d == 0 ? BRIGHT : DIM, a * own * k * (far ? .2f + .8f * off : off)));
            }
        }
    }

    static int which(int x, int y, int turn, float time, boolean calm) {
        int often = calm ? 0 : (int) (time * (.4f + 2.2f * chance(x, y, 7)) + chance(x, y, 8));
        return (int) (chance(x * 31 + turn, y, often) * SIGNS.length);
    }

    private static void sign(Glow.Canvas c, float u, int x, int y, int dot, int sign, int argb) {
        if (argb >>> 24 < 4) return;
        byte[] b = BOXES[sign];
        for (int i = 0; i < b.length; i += 4) c.quad((x + b[i] * dot) * u, (y + b[i + 1] * dot) * u, (x + b[i + 2] * dot) * u, (y + b[i + 3] * dot) * u, argb, argb, argb, argb);
    }

    // ---- the star

    /** Where the drop is that writes this column, in rows of the star: above it at first, past it at the end. One column after the other, not in their order. */
    private float drop(int x) {
        float begin = .56f * (x * 7 % SIDE) / (SIDE - 1);
        return -9 + (SIDE + 9) * (shown - begin) / .40f;
    }

    private void star(Glow.Canvas c, float u, int cell, int dot, int gap, int left, int top, float time, float a, boolean calm) {
        for (int x = 0; x < SIDE; x++) {
            float drop = drop(x);
            for (int y = 0; y < SIDE; y++) {
                int i = y * SIDE + x, px = left + x * cell, py = top + y * cell;
                if (STAR[y].charAt(x) != '#') continue;
                if (y > drop) {
                    box(c, u, px + gap, py + gap, px + cell - gap, py + cell - gap, argb(DIM, a * .07f));
                    continue;
                }
                if (litAt[i] == 0) litAt[i] = Math.max(time, 1e-6f);
                float age = time - litAt[i];
                if (!calm && age < .09f && shown < 1) sign(c, u, px + gap, py + gap, dot, which(x, y, 0, time * 4, false), argb(BRIGHT, a));
                else box(c, u, px, py, px + cell, py + cell, argb(BRIGHT, a * (calm ? Math.min(1, .2f + age * 4) : .82f + .18f * Math.min(1, age * 4))));
            }
            for (int d = 0; d < 9; d++) {   // the signs of the drop itself, outside the star
                int y = (int) Math.floor(drop) - d;
                if (y < -9 || y >= SIDE + 2 || y >= 0 && y < SIDE && STAR[y].charAt(x) == '#') continue;
                sign(c, u, left + x * cell + gap, top + y * cell + gap, dot, which(x, y + 40, 0, time, calm), argb(d == 0 ? BRIGHT : DIM, a * (d == 0 ? .95f : .6f * (1 - d / 9f)) * (y < SIDE ? 1 : .5f)));
            }
        }
    }

    // ---- the bar

    private void bar(Glow.Canvas c, float u, int cell, int middle, int y, float a) {
        int half = cell * 12, thick = Math.max(2, Math.round(cell * .25f)), x0 = middle - half, x1 = middle + half, end = x0 + Math.round((x1 - x0) * shown);
        box(c, u, x0, y, x1, y + thick, argb(DIM, a * .16f));
        if (end <= x0) return;
        box(c, u, x0, y, end, y + thick, argb(BRIGHT, a * .92f));
        int head = Math.min(cell, end - x0), r = Math.round(cell * 2.2f);
        float s = a * Math.min(1, (float) (end - x0) / cell);
        for (int i = 0; i < 4; i++) {   // light around its end, and a little along what is filled
            float p = i / 4f, q = (i + 1) / 4f;
            int in = snow(s * .55f * (1 - p) * (1 - p)), out = snow(s * .55f * (1 - q) * (1 - q));
            float e0 = end - head, g = r * p, k = r * q;
            c.quad(e0 * u, (y - k) * u, end * u, (y - g) * u, 0xFFFFFF, out, 0xFFFFFF, in);
            c.quad(e0 * u, (y + thick + g) * u, end * u, (y + thick + k) * u, 0xFFFFFF, in, 0xFFFFFF, out);
            c.quad((end + g) * u, y * u, (end + k) * u, (y + thick) * u, in, out, in, out);
            for (int j = 0; j < 4; j++) {
                float v = j / 4f, t = (j + 1) / 4f, m = r * v, n = r * t;
                int i0 = corner(s, p, v), i1 = corner(s, q, v), i2 = corner(s, p, t), i3 = corner(s, q, t);
                c.quad((end + g) * u, (y - n) * u, (end + k) * u, (y - m) * u, i2, i3, i0, i1);
                c.quad((end + g) * u, (y + thick + m) * u, (end + k) * u, (y + thick + n) * u, i0, i1, i2, i3);
            }
        }
    }

    private static int corner(float a, float x, float y) {
        float r = Math.max(0, 1 - (float) Math.sqrt(x * x + y * y));
        return snow(a * .55f * r * r);
    }

    // ---- small things

    private static void box(Glow.Canvas c, float u, int x0, int y0, int x1, int y1, int argb) {
        if (argb >>> 24 != 0 && x1 > x0) c.quad(x0 * u, y0 * u, x1 * u, y1 * u, argb, argb, argb, argb);
    }

    private static int argb(int rgb, float a) {
        return ee.vance.antimatter.plain.Old.clamp((int) (a * 255 + .5f), 0, 255) << 24 | rgb;
    }

    private static int snow(float a) {
        return argb(BRIGHT, a);
    }

    /** Always the same number between 0 and 1 for the same three. */
    private static float chance(int a, int b, int c) {
        int h = a * 0x27D4EB2D ^ b * 0x165667B1 ^ c * 0x9E3779B1;
        h = (h ^ h >>> 15) * 0x85EBCA6B;
        h = (h ^ h >>> 13) * 0xC2B2AE35;
        return ((h ^ h >>> 16) & 0xFFFFFF) / 16777216f;
    }

    /** As few rectangles as it takes, the widest first. */
    private static byte[] boxes(String[] rows) {
        boolean[][] on = new boolean[5][5];
        for (int y = 0; y < 5; y++) for (int x = 0; x < 5; x++) on[y][x] = rows[y].charAt(x) == '#';
        byte[] out = new byte[100];
        int n = 0;
        while (true) {
            int best = 0, bx = 0, by = 0, bw = 0, bh = 0;
            for (int y = 0; y < 5; y++) for (int x = 0; x < 5; x++) for (int w = 1, max = 5 - x; w <= max; w++) for (int h = 1; h <= 5 - y; h++) {
                int full = 0;
                for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) if (on[y + j][x + i]) full++;
                if (full == w * h && full > best) {
                    best = full;
                    bx = x;
                    by = y;
                    bw = w;
                    bh = h;
                }
            }
            if (best == 0) return java.util.Arrays.copyOf(out, n);
            for (int j = 0; j < bh; j++) for (int i = 0; i < bw; i++) on[by + j][bx + i] = false;
            out[n++] = (byte) bx;
            out[n++] = (byte) by;
            out[n++] = (byte) (bx + bw);
            out[n++] = (byte) (by + bh);
        }
    }
}
