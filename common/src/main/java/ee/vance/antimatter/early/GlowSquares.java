package ee.vance.antimatter.early;

import java.util.Arrays;

/**
 * The light inside a chosen control: smooth in its middle, an even grid of squares towards its ends. It is worked out for
 * the pixels of the window. The squares are as large as their cells in the middle, where nothing of them is seen; the gaps
 * between them open from nothing further out, and the light does not know of them.
 */
final class GlowSquares {
    private static final double GAPS = .22, HIGH = .2;
    /** From the middle (0) to the ends (1), when all of it is there: the light, and the part of its cell that a square fills. */
    private static final float[] LIGHT = new float[1025], FILLED = new float[1025];

    static {
        for (int i = 0; i < LIGHT.length; i++) {
            double d = i / 1024.;
            LIGHT[i] = (float) (.25 * Math.pow(1 - d, 1.25) + .045 * smooth(1, .75, d));
            FILLED[i] = (float) (1 - .72 * Math.pow(smooth(GAPS, 1.05, d), 1.25));
        }
    }

    /** What one picture consists of: rectangles in pixels from the upper left corner of the control, and the light of their corners. */
    private int[] at = new int[4096];
    private int n;
    private int wide, high, edge;

    private static final GlowSquares RESTS = new GlowSquares(), MOVES = new GlowSquares();

    static double smooth(double a, double b, double x) {
        x = ee.vance.antimatter.plain.Old.clamp((x - a) / (b - a), 0., 1.);
        return x * x * (3 - 2 * x);
    }

    /** {@code e}: 0 to 1, how far the light has come. Also asked for nothing, so that the tables are there before the first light. */
    static void draw(Glow.Canvas c, float x, float y, float w, float h, float e) {
        if (e <= 0) return;
        float u = c.pixel();
        int wide = Math.round(w / u), high = Math.round(h / u), edge = Math.round(1 / u);
        if (wide <= 2 * edge || high <= 2 * edge) return;
        GlowSquares g = e >= 1 ? RESTS : MOVES;
        if (e < 1 || g.wide != wide || g.high != high || g.edge != edge) g.work(wide, high, edge, Math.max(2, Math.round((h - 2) / 4.5f)), e * 1.9);
        for (int i = 0; i < g.n; i += 6) {
            int[] a = g.at;
            int top = a[i + 4], bottom = a[i + 5];
            c.quad(x + a[i] * u, y + a[i + 1] * u, x + a[i + 2] * u, y + a[i + 3] * u, top & 0xFF000000 | 0xFFFFFF, top << 8 & 0xFF000000 | 0xFFFFFF, bottom & 0xFF000000 | 0xFFFFFF, bottom << 8 & 0xFF000000 | 0xFFFFFF);
        }
    }

    // where a cell begins and ends in pixels, in parts of the same cover, across and down
    private final int[] across = new int[64], down = new int[64];
    private final double[] coverX = new double[64], coverY = new double[64];
    /** The light where these parts meet, a row of them after the other. */
    private final double[] lights = new double[65 * 65];

    private void work(int wide, int high, int edge, int rows, double front) {
        this.wide = wide;
        this.high = high;
        this.edge = edge;
        n = 0;
        double p = (high - 2 * edge) / (double) rows, odd = rows % 2 / 2., hw = wide / 2., hh = high / 2.;
        int columns = (int) Math.ceil((hw - edge) / p);
        for (int j = (int) Math.floor((edge + .5 - hh) / p + odd); j <= Math.floor((high - edge - .5 - hh) / p + odd); j++) {
            double my = (j + .5 - odd) * p;
            for (int i = -columns; i < columns; i++) {
                double mx = (i + .5) * p, d = away(mx / hw, my / hh), on = smooth(0, .7, front - d);
                double side = p / 2 * on * from(FILLED, d);
                if (side <= .02) continue;
                // near the middle the light bends within a square, on a small button even more; where a pixel is a unit of the menu each one counts
                int most = d >= 4 * p / hw ? high : edge == 1 ? 1 : (int) Math.ceil(p / (p > .15 * hw ? 6 : 2));
                int nx = parts(across, coverX, hw + mx, p, p / 2 - side, edge, wide - edge, most), ny = parts(down, coverY, hh + my, p, p / 2 - side, edge, high - edge, most);
                for (int b = 0; b <= ny; b++) for (int a = 0; a <= nx; a++) lights[b * 65 + a] = light((across[a] - hw) / hw, (down[b] - hh) / hh, front);
                for (int b = 0; b < ny; b++) {
                    for (int a = 0; a < nx; a++) {
                        double cover = 255 * coverX[a] * coverY[b];
                        if (cover <= 0) continue;
                        int x0 = across[a], x1 = across[a + 1], y0 = down[b], y1 = down[b + 1], k = b * 65 + a;
                        int top = alpha(cover * lights[k]) << 24 | alpha(cover * lights[k + 1]) << 16, bottom = alpha(cover * lights[k + 65]) << 24 | alpha(cover * lights[k + 66]) << 16;
                        if (most == 1) top = bottom = alpha(cover * light((x0 + .5 - hw) / hw, (y0 + .5 - hh) / hh, front)) * 0x01010000;
                        if ((top | bottom) == 0) continue;
                        if (n + 6 > at.length) at = Arrays.copyOf(at, 2 * n);
                        at[n] = x0;
                        at[n + 1] = y0;
                        at[n + 2] = x1;
                        at[n + 3] = y1;
                        at[n + 4] = top;
                        at[n + 5] = bottom;
                        n += 6;
                    }
                }
            }
        }
    }

    /** The pixels of a cell along one axis, neighbours of the same cover together. {@code gap}: half of the gap to the next square, {@code most}: pixels in one part. How many parts. */
    private static int parts(int[] from, double[] cover, double middle, double p, double gap, int first, int end, int most) {
        int a = Math.max(first, (int) Math.ceil(middle - p / 2 - .5)), b = Math.min(end, (int) Math.ceil(middle + p / 2 - .5)), n = 0;
        for (int k = a; k < b; k++) {
            double to = p / 2 - Math.abs(k + .5 - middle), seen = 1 - ee.vance.antimatter.plain.Old.clamp(Math.min(to + .5, gap) - Math.max(to - .5, -gap), 0., 1.);
            if (n > 0 && k - from[n - 1] < most && Math.abs(cover[n - 1] - seen) < 1e-6) continue;
            from[n] = k;
            cover[n++] = seen;
        }
        from[n] = Math.max(a, b);
        return n;
    }

    /** 0 in the middle, 1 at the left and right end. */
    private static double away(double u, double v) {
        return Math.sqrt(u * u + v * v * HIGH * HIGH);
    }

    private static double from(float[] table, double d) {
        double k = Math.min(d, 1) * 1024;
        int i = Math.min(1023, (int) k);
        return table[i] + (table[i + 1] - table[i]) * (k - i);
    }

    private static double light(double u, double v, double front) {
        double d = away(u, v);
        return from(LIGHT, d) * smooth(0, .45, front - d);
    }

    /** Rounded, and the half step that the page adds on average against bands. */
    private static int alpha(double a) {
        return (int) (a + 1.05);
    }
}
