package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** terrain.faceSkip: whenever FaceBins.same holds for two eyes, every layer's visible bins are the same at both. */
class FaceBinsTest {
    private static float[] planes(Random r) {
        float[] p = new float[MeshPrep.BINS];
        for (int b = 1; b < MeshPrep.BINS; b++) {
            switch (r.nextInt(8)) {
                case 0 -> p[b] = (b & 1) == 0 ? Float.POSITIVE_INFINITY : Float.NEGATIVE_INFINITY; // no quads in the bin
                case 1 -> p[b] = r.nextInt(17); // on a block boundary
                case 2 -> p[b] = -1 + r.nextFloat() * 18; // models reaching out of the section
                default -> p[b] = r.nextInt(16) + r.nextInt(17) / 16f;
            }
        }
        return p;
    }

    @Test
    void storedMaskCoversAllCameraMovementBeforeTheNextScan() {
        Random r = new Random(412);
        // Each signed distance is linear. Test the corners of the allowed camera box,
        // including simultaneous motion along the two axes of a plant face.
        double step = Math.nextDown(Occlusion.FACE_SLACK);
        float[] p = new float[FaceBands.DIRECTIONS + 1];
        for (int i = 1; i < p.length; i += 2) {
            p[i] = p[i + 1] = i == 7 ? 0 : i == 9 ? 16 : 8;
        }
        for (int t = 0; t < 10_000; t++) {
            double x = 4 + 8 * r.nextDouble();
            double y = 4 + 8 * r.nextDouble();
            double z = 4 + 8 * r.nextDouble();
            int kept = FaceBins.visible(p, 0, 0, 0, x, y, z);
            for (int corner = 0; corner < 8; corner++) {
                double cx = x + ((corner & 1) == 0 ? step : -step);
                double cy = y + ((corner & 2) == 0 ? step : -step);
                double cz = z + ((corner & 4) == 0 ? step : -step);
                double[] coordinates = {cy, cz, cx, cx - cz, cx + cz};
                for (int axis = 0; axis < coordinates.length; axis++) {
                    int neg = 1 + 2 * axis;
                    double margin = axis < 3 ? Terrain.FACING_MARGIN : 2 * Terrain.FACING_MARGIN;
                    if (coordinates[axis] < p[neg] + margin) assertTrue((kept & (1 << neg)) != 0);
                    if (coordinates[axis] > p[neg + 1] - margin) assertTrue((kept & (2 << neg)) != 0);
                }
            }
        }
    }

    @Test
    void sameMeansSameBins() {
        Random r = new Random(21);
        int held = 0;
        int failed = 0;
        for (int t = 0; t < 400_000; t++) {
            int x = 16 * (r.nextInt(50) - 25);
            int y = 16 * (r.nextInt(24) - 4);
            int z = 16 * (r.nextInt(50) - 25);
            int layers = 1 + r.nextInt(3);
            float[][] ps = new float[layers][];
            float[] b = new float[FaceBins.BOUNDS];
            FaceBins.clear(b);
            for (int l = 0; l < layers; l++) {
                ps[l] = planes(r);
                FaceBins.widen(b, ps[l]);
            }
            // eye A near the section often (decisions near their thresholds), eye B a short move away
            double ax = x + (r.nextBoolean() ? r.nextDouble() * 40 - 12 : r.nextDouble() * 400 - 200);
            double ay = y + (r.nextBoolean() ? r.nextDouble() * 40 - 12 : r.nextDouble() * 200 - 100);
            double az = z + (r.nextBoolean() ? r.nextDouble() * 40 - 12 : r.nextDouble() * 400 - 200);
            double step = r.nextInt(4) == 0 ? 8 : 1.5;
            double bx = ax + (r.nextDouble() * 2 - 1) * step;
            double by = ay + (r.nextDouble() * 2 - 1) * step;
            double bz = az + (r.nextDouble() * 2 - 1) * step;
            if (FaceBins.same(x, y, z, b, 0, ax, ay, az, bx, by, bz)) {
                held++;
                for (int l = 0; l < layers; l++) {
                    assertEquals(FaceBins.visible(ps[l], x, y, z, ax, ay, az), FaceBins.visible(ps[l], x, y, z, bx, by, bz),
                            "section " + x + "," + y + "," + z + " eyes " + ax + "," + ay + "," + az + " / " + bx + "," + by + "," + bz);
                }
            } else {
                failed++;
            }
        }
        assertTrue(held > 50_000 && failed > 50_000, "both answers tested: " + held + " / " + failed);
    }
}
