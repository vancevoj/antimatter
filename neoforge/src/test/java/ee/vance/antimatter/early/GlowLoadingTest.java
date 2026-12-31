package ee.vance.antimatter.early;

import org.junit.jupiter.api.Test;

import java.util.BitSet;

import static org.junit.jupiter.api.Assertions.*;

class GlowLoadingTest {
    /** Counts, and remembers which pixels are fully white. */
    private static final class Sheet implements Glow.Canvas {
        final int w, h;
        final BitSet white = new BitSet();
        int quads;

        Sheet(int w, int h) {
            this.w = w;
            this.h = h;
        }

        @Override
        public void quad(float x0, float y0, float x1, float y1, int tl, int tr, int bl, int br) {
            quads++;
            assertTrue(x1 > x0 && y1 > y0, "turned round or empty");
            if (tl >>> 24 > 160 && tl == br) for (float v : new float[]{x0, y0, x1, y1}) assertTrue(Math.abs(v * 2 - Math.round(v * 2)) < .001, "between two pixels: " + v);
            if (tl != 0xFFFFFFFF || tr != tl || bl != tl || br != tl) return;
            for (int y = Math.max(0, Math.round(y0 * 2)); y < Math.min(h, Math.round(y1 * 2)); y++) for (int x = Math.max(0, Math.round(x0 * 2)); x < Math.min(w, Math.round(x1 * 2)); x++) white.set(y * w + x);
        }

        @Override
        public void text(String s, float x, float y, float scale, int argb) {
            fail("no font is there while the game loads");
        }

        @Override
        public int width(String s) {
            return fail("no font is there while the game loads");
        }

        @Override
        public float pixel() {
            return .5f;
        }
    }

    private static Sheet at(GlowLoading look, int w, int h, float progress, float time, boolean calm) {
        Sheet s = new Sheet(w, h);
        look.picture(s, w / 2f, h / 2f, progress, 1, time, calm);
        return s;
    }

    /** Squares of the star that are white, by the size a square has in this window. */
    private static int squares(Sheet s, int cell) {
        return s.white.cardinality() / (cell * cell);
    }

    @Test
    void theStarIsWrittenAsLoadingGoesOnAndCompleteAtTheEnd() {
        for (boolean calm : new boolean[]{false, true}) {
            var look = new GlowLoading();
            int cell = 20, before = 0;
            assertEquals(0, squares(at(look, 1920, 1080, 0, 0, calm), cell));
            for (int i = 1; i <= 300; i++) {
                int now = squares(at(look, 1920, 1080, i / 300f, i / 60f, calm), cell);
                if (i % 30 == 0) {
                    assertTrue(now >= before, i + ": " + now + " after " + before);
                    before = now;
                }
            }
            assertTrue(before > 40, "most of it is there when loading is nearly done: " + before);
            for (int i = 0; i < 90; i++) at(look, 1920, 1080, 1, 5 + i / 60f, calm);
            assertEquals(89, squares(at(look, 1920, 1080, 1, 6.6f, calm), cell));
        }
    }

    @Test
    void loadingThatGoesBackOrIsOutOfRangeTakesNothingAway() {
        var look = new GlowLoading();
        for (int i = 0; i < 120; i++) at(look, 1920, 1080, 1.5f, i / 60f, true);
        assertEquals(89, squares(at(look, 1920, 1080, Float.MIN_VALUE, 3, true), 20));
        assertEquals(89, squares(at(look, 1920, 1080, -1, 4, true), 20));
    }

    @Test
    void calmMeansNoSignChanges() {
        boolean changes = false;
        for (int x = 0; x < 40; x++) for (int i = 0; i < 100; i++) {
            assertEquals(GlowLoading.which(x, 7, 2, 0, true), GlowLoading.which(x, 7, 2, i / 10f, true));
            changes |= GlowLoading.which(x, 7, 2, 0, false) != GlowLoading.which(x, 7, 2, i / 10f, false);
        }
        assertTrue(changes);
    }

    @Test
    void everyWindowGetsAPictureAndNoneTooMuchOfIt() {
        int[][] sizes = {{1, 1}, {320, 240}, {854, 480}, {1920, 1080}, {3440, 1440}, {5120, 1440}, {3840, 2160}, {1080, 1920}, {7680, 4320}};
        for (int[] s : sizes) {
            var look = new GlowLoading();
            for (int i = 0; i < 40; i++) assertTrue(at(look, s[0], s[1], i / 40f, i / 4f, false).quads < 9000, s[0] + " by " + s[1]);
        }
    }
}
