package ee.vance.antimatter.terrain;

import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DistantAnimalsTest {
    @Test
    void skipExtraCaptureIfTimeOrMotionLimitsWouldPreventReuse() {
        assertTrue(DistantAnimals.worthSaving(1_000_000, .15));
        assertFalse(DistantAnimals.worthSaving(1_700_000, .01));
        assertFalse(DistantAnimals.worthSaving(120_000, .20));
        assertFalse(DistantAnimals.worthSaving(0, .01));
        assertFalse(DistantAnimals.worthSaving(1, Double.NaN));
    }

    @Test
    void onlyDistantGroupsEntirelyWithinSavedRowsQualify() {
        var m = new Matrix4f().perspective(1.2f, 16f / 9, .05f, 500);
        assertTrue(DistantAnimals.inside(m, 90, 0, 900, 540));
        assertFalse(DistantAnimals.inside(m, 40, -30, 900, 540));
        assertFalse(DistantAnimals.inside(m, 90, 16, 900, 540));
        assertFalse(DistantAnimals.inside(m, 90, 0, 900, 901));
        assertFalse(DistantAnimals.inside(m, Double.NaN, 0, 900, 540));
        assertFalse(DistantAnimals.inside(m, 80, Double.NEGATIVE_INFINITY, 900, 540));
    }

    @Test
    void rotatedBoundsIncludeTheHeadAndTheShadowMargin() {
        var rng = new Random(9952);
        int accepted = 0;
        for (int i = 0; i < 2000; i++) {
            var m = new Matrix4f().perspective(rng.nextFloat(.6f, 2f), rng.nextFloat(.7f, 3f), .05f, 512)
                    .rotateXYZ(rng.nextFloat()*6, rng.nextFloat()*6, rng.nextFloat()*6);
            double w = rng.nextDouble(41, 180);
            double v = w * rng.nextDouble(-1, 1);
            int rows = rng.nextInt(100, 901);
            if (!DistantAnimals.inside(m, w, v, 900, rows)) continue;
            accepted++;
            for (int j = 0; j < 50; j++) {
                var p = new Vector3d(rng.nextGaussian(), rng.nextGaussian(), rng.nextGaussian()).normalize(3);
                double clipY = v + m.m01()*p.x + m.m11()*p.y + m.m21()*p.z;
                double depth = w + m.m03()*p.x + m.m13()*p.y + m.m23()*p.z;
                assertTrue((clipY / depth + 1) * 450 < rows - 3);
            }
        }
        assertTrue(accepted > 500);
    }
}
