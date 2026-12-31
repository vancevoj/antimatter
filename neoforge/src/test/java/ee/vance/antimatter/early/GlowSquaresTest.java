package ee.vance.antimatter.early;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** A chosen control: its corners stand still, and the light inside is, pixel for pixel, the one that was chosen on the page. */
class GlowSquaresTest {
    /** Draws like the graphics card: every pixel of the window whose middle lies in a rectangle, two triangles each. */
    private static final class Board implements Glow.Canvas {
        final int wide, high, scale, left, top;
        final double[] light;
        final List<String> corners = new ArrayList<>();
        final List<String> texts = new ArrayList<>();
        int quads, twice;

        Board(int w, int h, int scale, int left, int top) {
            this.wide = w * scale;
            this.high = h * scale;
            this.scale = scale;
            this.left = left;
            this.top = top;
            light = new double[wide * high];
        }

        @Override
        public void quad(float x0, float y0, float x1, float y1, int tl, int tr, int bl, int br) {
            quads++;
            double a0 = (x0 - left) * scale, b0 = (y0 - top) * scale, a1 = (x1 - left) * scale, b1 = (y1 - top) * scale;
            if (a0 < -.01 || b0 < -.01 || a1 > wide + .01 || b1 > high + .01) {
                corners.add(x0 + " " + y0 + " " + x1 + " " + y1 + " " + (tl >>> 24));
                return;
            }
            if ((tl & 0xFFFFFF) != 0xFFFFFF) return;   // only the light inside is pure white
            for (int y = (int) Math.ceil(b0 - .501); y < Math.min(high, Math.ceil(b1 - .501)); y++) {
                for (int x = (int) Math.ceil(a0 - .501); x < Math.min(wide, Math.ceil(a1 - .501)); x++) {
                    double u = (x + .5 - a0) / (a1 - a0), v = (y + .5 - b0) / (b1 - b0), p = tl >>> 24, q = tr >>> 24, r = bl >>> 24, s = br >>> 24;
                    if (light[y * wide + x] > 0) twice++;
                    light[y * wide + x] += v > u ? p + v * (r - p) + u * (s - r) : p + u * (q - p) + v * (s - q);
                }
            }
        }

        @Override
        public void text(String s, float x, float y, float scale, int argb) {
            if (argb >>> 24 >= 128) texts.add(s + " " + x + " " + y + " " + Integer.toHexString(argb));   // not the glow around words
        }

        @Override
        public int width(String s) {
            return s.length() * 6;
        }

        @Override
        public float pixel() {
            return 1f / scale;
        }

        int at(int x, int y) {
            return (int) Math.round(light[y * wide + x]);
        }
    }

    private static double open(double b, double g) {
        return 1 - Math.max(0, Math.min(1, Math.min(b + .5, g) - Math.max(b - .5, -g)));
    }

    /** The function mix(rows, .22) of the page, line for line. */
    private static double[] page(int w, int h, int s, int rows, double e) {
        double p = (h - 2 * s) / (double) rows, odd = rows % 2 / 2., front = e * 1.9, hw = w / 2., hh = h / 2.;
        double[] out = new double[w * h];
        for (int y = s; y < h - s; y++) {
            double v = y + .5 - hh, j = Math.floor(v / p + odd), ly = Math.abs(v - (j + .5 - odd) * p);
            for (int x = s; x < w - s; x++) {
                double u = x + .5 - hw, i = Math.floor(u / p), lx = Math.abs(u - (i + .5) * p), dc = Math.hypot((i + .5) * p / hw, (j + .5 - odd) * p / hh * .2);
                double side = p / 2 * GlowSquares.smooth(0, .7, front - dc) * (1 - .72 * Math.pow(GlowSquares.smooth(.22, 1.05, dc), 1.25));
                if (side <= .02) continue;
                double cover = open(p / 2 - lx, p / 2 - side) * open(p / 2 - ly, p / 2 - side), d = Math.hypot(u / hw, v / hh * .2);
                double light = (.25 * Math.pow(Math.max(0, 1 - d), 1.25) + .045 * GlowSquares.smooth(1, .75, d)) * GlowSquares.smooth(0, .45, front - d);
                out[y * w + x] = Math.rint(255 * cover * light + (x * 7 + y * 13) % 16 / 16.);
            }
        }
        return out;
    }

    @Test
    void everyPixelIsThatOfThePage() {
        int[][] sizes = {{310, 20, 4}, {150, 20, 4}, {98, 20, 4}, {20, 20, 4}, {310, 17, 3}, {200, 11, 2}};
        for (int scale = 1; scale <= 4; scale++) for (int[] z : sizes) for (float t : new float[]{.05f, .2f, .35f, .5f, .8f, 1}) {
            float e = Glow.eased(t, true);
            Board b = new Board(z[0], z[1], scale, 37, 11);
            GlowSquares.draw(b, 37, 11, z[0], z[1], e);
            double[] page = page(b.wide, b.high, scale, z[2], e);
            int off = 0;
            for (int i = 0; i < page.length; i++) {
                double d = Math.abs(Math.round(b.light[i]) - page[i]);
                String where = z[0] + " by " + z[1] + " at scale " + scale + ", t " + t + ", pixel " + i % b.wide + " " + i / b.wide;
                assertTrue(d <= 2, where + ": " + b.light[i] + " for " + page[i]);
                if (d > 1) off++;
            }
            assertTrue(off <= page.length / 300 + 2, off + " of " + page.length);
            assertEquals(0, b.twice, "neighbours do not overlap");
            assertTrue(b.corners.isEmpty(), "nothing outside");
        }
    }

    /** Read from the page itself, which ran with t held still: buttons 310 and 98 wide at scale 2. */
    @Test
    void theValuesReadFromThePage() {
        int[][] places = {{310, 20}, {350, 11}, {249, 27}, {560, 19}, {30, 6}, {323, 3}}, small = {{98, 20}, {138, 11}, {37, 27}, {136, 19}, {30, 6}, {111, 3}};
        float[] t = {.2f, .5f, 1};
        int[][] wide = {{75, 47, 60, 0, 0, 63}, {76, 63, 60, 0, 0, 63}, {76, 63, 60, 0, 0, 63}}, narrow = {{72, 0, 0, 1, 0, 59}, {75, 32, 26, 34, 26, 59}, {75, 32, 26, 34, 26, 59}};
        for (int k = 0; k < 3; k++) {
            Board a = new Board(310, 20, 2, 0, 0), b = new Board(98, 20, 2, 0, 0);
            GlowSquares.draw(a, 0, 0, 310, 20, Glow.eased(t[k], true));
            GlowSquares.draw(b, 0, 0, 98, 20, Glow.eased(t[k], true));
            for (int i = 0; i < 6; i++) {
                assertEquals(wide[k][i], a.at(places[i][0], places[i][1]), 2, "wide, t " + t[k] + ", place " + i);
                assertEquals(narrow[k][i], b.at(small[i][0], small[i][1]), 2, "small, t " + t[k] + ", place " + i);
            }
        }
    }

    private static Board drawn(Glow.State s, boolean hot) {   // without Glow.frame: the title screen does not call it either
        Board b = new Board(150, 20, 2, 100, 60);
        Glow.button(b, s, 100, 60, 150, 20, "Apply", true, hot);
        return b;
    }

    private static double sum(Board b) {
        double sum = 0;
        for (double a : b.light) sum += a;
        return sum;
    }

    @Test
    void theCornersAreThereAtOnceAndStandStillAndSoDoTheWords() throws InterruptedException {
        Glow.State s = new Glow.State();
        Board calm = drawn(s, false);
        assertTrue(calm.corners.isEmpty() && calm.texts.size() == 1);
        List<String> first = drawn(s, true).corners;
        assertEquals(8, first.size());
        for (String c : first) assertTrue(c.endsWith(" 255"), c);
        for (int i = 0; i < 40; i++) {
            Thread.sleep(3);
            Board b = drawn(s, true);
            assertEquals(first, b.corners);
            assertEquals(calm.texts, b.texts);
        }
        assertTrue(drawn(s, false).corners.isEmpty());
    }

    @Test
    void itOpensRestsAndCloses() throws InterruptedException {
        Glow.State s = new Glow.State();
        drawn(s, false);
        long begin = System.nanoTime();
        double before = 0;
        while (s.run < 1) {
            double now = sum(drawn(s, true));
            assertTrue(now >= before - 60, "it only grows: " + before + " to " + now);
            before = now;
            Thread.sleep(4);
        }
        assertTrue(System.nanoTime() - begin > 440_000_000L);
        double[] rest = drawn(s, true).light;
        Thread.sleep(30);
        assertArrayEquals(rest, drawn(s, true).light, "it stands still");
        drawn(s, false);
        Thread.sleep(260);
        assertEquals(0, sum(drawn(s, false)), "gone");
    }

    /** Coming and going at random: what is seen goes on from where it is. */
    @Test
    void turningRoundIsNoJump() throws InterruptedException {
        Glow.State s = new Glow.State();
        java.util.Random random = new java.util.Random(4);
        boolean hot = false;
        Glow.touch(s, false);
        float before = 0;
        long at = System.nanoTime();
        int turns = 0;
        for (int i = 0; i < 600; i++) {
            if (random.nextInt(30) == 0) {
                hot = !hot;
                turns++;
            }
            Thread.sleep(1);
            long from = at;
            Glow.touch(s, hot);
            at = System.nanoTime();
            float now = Glow.eased(s.run, s.opens), most = (at - from + 200_000) / 1e9f * Math.max(2.2f / .46f, 1.5f / .24f) + .001f;   // the steepest moment of either way
            assertTrue(Math.abs(now - before) <= most, "from " + before + " to " + now + " in " + (at - from) / 1000 + " us");
            assertTrue(hot ? now >= before - .001f : now <= before + .001f, "and the right way");
            before = now;
        }
        assertTrue(turns > 5);
    }

    @Test
    void whatItCosts() {
        Paper p = new Paper();
        for (float e : new float[]{.6f, 1}) {
            long sum = 0;
            for (int i = 0; i < 6000; i++) {
                p.quads = 0;
                long t0 = System.nanoTime();
                GlowSquares.draw(p, 0, 0, 310, 20, e == 1 ? 1 : e + i * 1e-6f);
                if (i >= 3000) sum += System.nanoTime() - t0;
            }
            System.out.println((e == 1 ? "at rest: " : "while it moves: ") + sum / 3000 / 1000 + " us, " + p.quads + " rectangles");
            assertTrue(sum / 3000 < (e == 1 ? 100_000 : 1_000_000) && p.quads < 2600);
        }
    }

    private static final class Paper implements Glow.Canvas {
        int quads;

        @Override
        public void quad(float x0, float y0, float x1, float y1, int tl, int tr, int bl, int br) {
            quads++;
        }

        @Override
        public void text(String s, float x, float y, float scale, int argb) {
        }

        @Override
        public int width(String s) {
            return 0;
        }

        @Override
        public float pixel() {
            return .5f;
        }
    }
}
