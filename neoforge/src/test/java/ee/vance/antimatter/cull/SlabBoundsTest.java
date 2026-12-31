package ee.vance.antimatter.cull;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

final class SlabBoundsTest {
    @Test
    void projectedEdgesMatchAllCornersAndBothPlanes() {
        var r = new Random(83192);
        for (int sample = 0; sample < 250_000; sample++) {
            int x = r.nextInt(59_999_998) - 29_999_999;
            // Include a camera on the plane and a target touching it, both directions.
            double before = x - (sample % 5 == 0 ? 0 : r.nextDouble() * 256);
            double after = x + 1 + (sample % 7 == 0 ? 0 : r.nextDouble() * 256);
            boolean forward = (sample & 1) == 0;
            double eye = forward ? before : after;
            double lo = forward ? after : before - r.nextDouble() * 32;
            double hi = forward ? after + r.nextDouble() * 32 : before;
            double camera = r.nextInt(59_999_998) - 29_999_999 + r.nextDouble();
            double a = camera + r.nextDouble() * 180 - 90;
            double b = a + (sample % 11 == 0 ? 0 : r.nextDouble() * 32);
            if (sample % 13 == 0) a = b = Math.floor(camera) + 0.0001;
            double min = Double.POSITIVE_INFINITY;
            double max = Double.NEGATIVE_INFINITY;
            // The other transverse coordinate duplicates each of these eight projected values.
            for (int mask = 0; mask < 8; mask++) {
                double t = (x + (mask & 1) - eye) / (((mask & 2) == 0 ? lo : hi) - eye);
                double y = camera + t * (((mask & 4) == 0 ? a : b) - camera);
                min = Math.min(y, min);
                max = Math.max(y, max);
            }
            double near = SlabProof.ratio(eye, lo, hi, x, false);
            double far = SlabProof.ratio(eye, lo, hi, x, true);
            assertTrue(near >= 0 && near <= far && far <= 1);
            assertEquals((int) Math.floor(min - .0001), SlabProof.projected(camera, a, near, far, false));
            assertEquals((int) Math.floor(max + .0001), SlabProof.projected(camera, b, near, far, true));
        }
    }

    @Test
    void tryMiddleFirstButNeverReuseABrokenWall() {
        class World implements SlabProof.Blocks {
            int wall = 14, reads;
            public boolean solid(int x, int y, int z) {
                return x == wall;
            }
            public boolean solidAndDrawn(int x, int y, int z) {
                reads++;
                return solid(x, y, z);
            }
        }
        var w = new World();
        var p = new SlabProof();
        assertTrue(p.hidden(.1, .5, .5, 30, .1, .1, 31, .9, .9, w));
        assertEquals(SlabProof.MIDDLE, p.wonAxis);
        p.hintAxis = p.wonAxis;
        int first = w.reads;
        w.reads = 0;
        assertTrue(p.hidden(.1, .5, .5, 30, .1, .1, 31, .9, .9, w));
        assertTrue(w.reads < first);
        w.wall = -1;
        assertFalse(p.hidden(.1, .5, .5, 30, .1, .1, 31, .9, .9, w));
        w.wall = 29;
        assertTrue(p.hidden(.1, .5, .5, 30, .1, .1, 31, .9, .9, w));
    }
}
