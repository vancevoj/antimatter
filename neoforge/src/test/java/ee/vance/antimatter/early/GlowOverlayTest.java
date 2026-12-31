package ee.vance.antimatter.early;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class GlowOverlayTest {
    /** Notes down what is drawn. Every letter is six wide, as the widest of the game's. */
    private static final class Paper implements Glow.Canvas {
        final List<float[]> quads = new ArrayList<>();
        final List<String> texts = new ArrayList<>();
        final List<float[]> places = new ArrayList<>();
        boolean quadAfterText;

        @Override
        public void quad(float x0, float y0, float x1, float y1, int tl, int tr, int bl, int br) {
            quads.add(new float[]{x0, y0, x1, y1});
            quadAfterText |= !texts.isEmpty();
        }

        @Override
        public void text(String s, float x, float y, float scale, int argb) {
            texts.add(s);
            places.add(new float[]{x, y, x + width(s) * scale, y + 8 * scale});
        }

        @Override
        public int width(String s) {
            return s.length() * 6;
        }

        @Override
        public float pixel() {
            return .5f;
        }
    }

    private static Glow.Overlay filled(String fps) {
        Glow.Overlay o = new Glow.Overlay();
        o.fps = fps;
        o.low = "1% low 97";
        o.frame = "6.9 ms";
        o.cpu = "6.1 cores";
        o.thread = "Antimatter mesh worker 12 with a long name";
        o.share = "64%";
        o.gpu = "5.20 ms";
        o.memory = "3.1 / 4.0 GB";
        o.used = .78f;
        for (int i = 0; i < Glow.BARS; i++) o.bars[i] = i == 5 ? 4 : .33f;
        o.slow[5] = true;
        return o;
    }

    @Test
    void everythingStaysInsideAndNothingOverlaps() {
        Paper p = new Paper();
        Glow.overlay(p, filled("144"));
        for (float[] q : p.quads) {
            assertTrue(q[0] >= 0 && q[1] >= 0 && q[2] <= Glow.OVERLAY_W && q[3] <= Glow.OVERLAY_H, q[0] + " " + q[1] + " " + q[2] + " " + q[3]);
        }
        for (float[] a : p.places) assertTrue(a[0] >= 7 && a[2] <= Glow.OVERLAY_W - 7 && a[3] <= Glow.OVERLAY_H - 8, a[0] + " to " + a[2]);
        for (String s : new String[]{"144", "FPS", "1% low 97", "6.9 ms", "CPU", "6.1 cores", "64%", "GPU", "5.20 ms", "Memory", "3.1 / 4.0 GB"}) assertTrue(p.texts.contains(s), s);
        assertTrue(p.texts.stream().anyMatch(s -> s.startsWith("Antimatter mesh") && s.endsWith("...")));
        assertTrue(!p.quadAfterText, "rectangles first: two batches");
    }

    @Test
    void aHugeNumberPushesTheCornerOutInsteadOfRunningIntoIt() {
        Paper p = new Paper();
        Glow.overlay(p, filled("99999"));
        assertTrue(p.texts.contains("99999") && !p.texts.contains("1% low 97"));
    }

    @Test
    void theGraphIsThereBeforeAnythingIsMeasured() {
        Paper empty = new Paper(), full = new Paper();
        Glow.overlay(empty, new Glow.Overlay());
        Glow.overlay(full, filled("60"));
        assertTrue(full.quads.size() >= empty.quads.size() + Glow.BARS + 2, "a bar for every slice, and light beside the slow one");
        assertTrue(empty.quads.stream().anyMatch(q -> q[1] == 45 && q[2] - q[0] == Glow.OVERLAY_W - 16), "its ground line");
    }
}
