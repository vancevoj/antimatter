package ee.vance.antimatter.terrain;

import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FlightClipTest {
    private final FlightClip clip = new FlightClip();
    private final Matrix4f view = new Matrix4f().setPerspective((float) Math.toRadians(70), 16f / 9, 0.05f, 512);
    private final SectionData section = new SectionData();
    private final int[] x = {32}, y = {0}, z = {-32};

    private boolean update(int layers, double cx, boolean rebuild) {
        return clip.update(layers, view, cx, 0, 0, rebuild, 1, new SectionData[]{section}, new int[]{3}, x, y, z);
    }

    @Test
    void onlyOffscreenLayerIsSkippedAndMotionRestoresIt() {
        section.bounds[0] = new float[]{0, 0, 0, 16, 16, 16};
        section.bounds[1] = new float[]{12, 0, 0, 16, 16, 16};
        assertTrue(update(3, 0, false));
        assertFalse(clip.hidden(0, 0));
        assertTrue(clip.hidden(0, 1));
        view.rotateY(-0.001f);
        assertFalse(update(3, 0.7, false));
        assertTrue(clip.hidden(0, 1));
        view.rotateY(0.4f);
        assertTrue(update(3, 0.7, false));
        assertFalse(clip.hidden(0, 1));
    }

    @Test
    void replacesStaleBoundsAndRestoresCommandsWhenIneligible() {
        section.bounds[0] = new float[]{12, 0, 0, 16, 16, 16};
        assertTrue(update(3, 0, true));
        assertTrue(clip.hidden(0, 0));
        assertFalse(clip.hidden(0, 1));
        assertTrue(update(2, 0, false));
        assertFalse(clip.hidden(0, 0));
        assertTrue(update(3, 0, false));
        assertTrue(update(0, 0, false));
        assertFalse(clip.hidden(0, 0));
        assertTrue(update(3, 0, false));
        section.bounds[0] = new float[]{16, 0, 0, 12, 16, 16};
        assertTrue(update(3, 0, true));
        assertFalse(clip.hidden(0, 0));
        section.bounds[0] = new float[]{12, 0, 0, 16, 16, 16};
        assertTrue(update(3, 0, true));
        view.identity();
        assertTrue(update(3, 0, false));
        assertFalse(clip.hidden(0, 0));
    }

    @Test
    void groupingNeverHidesALayerKeptByItsOwnBounds() {
        var random = new java.util.Random(8128);
        section.vCount[0] = section.vCount[1] = 4;
        for (int i = 0; i < 2000; i++) {
            x[0] = random.nextInt(401) - 200;
            y[0] = random.nextInt(125) - 62;
            z[0] = random.nextInt(401) - 200;
            for (int l = 0; l < 2; l++) {
                int sx = random.nextInt(14), sy = random.nextInt(14), sz = random.nextInt(14);
                section.bounds[l] = new float[]{sx, sy, sz, sx + 3, sy + 2, sz + 3};
            }
            section.boundsChanged();
            view.rotateY(0.09f);
            update(3, 0, true);
            boolean a = clip.hidden(0, 0), b = clip.hidden(0, 1);
            update(1, 0, true);
            assertFalse(a && !clip.hidden(0, 0));
            update(2, 0, true);
            assertFalse(b && !clip.hidden(0, 1));
        }
    }

    @Test
    void largeWorldCoordinatesAndGrazingViewStayConservative() {
        x[0] += 25_000_000;
        section.bounds[1] = new float[]{8, 0, 0, 16, 16, 16};
        update(3, 25_000_000, true);
        assertFalse(clip.hidden(0, 1));
        update(3, 25_000_000.7, false);
        assertFalse(clip.hidden(0, 1));
        update(3, 24_999_982, false);
        assertTrue(clip.hidden(0, 1));
    }
}
