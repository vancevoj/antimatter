package ee.vance.antimatter.fg;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FgMathTest {
    static FgMath.Cam cam(double x, double y, double z, float yaw, float pitch, long t) {
        FgMath.Cam c = new FgMath.Cam();
        c.x = x;
        c.y = y;
        c.z = z;
        c.yaw = yaw;
        c.pitch = pitch;
        c.projection.set(new Matrix4f().perspective((float) Math.toRadians(70), 16f / 9f, 0.05f, 512f));
        c.time = t;
        return c;
    }

    /** NDC (with depth) of a world point seen by a camera, the way the game renders it (camera-relative). */
    static Vector4f ndc(FgMath.Cam c, double wx, double wy, double wz) {
        Vector4f clip = c.viewProjection(new Matrix4f()).transform(new Vector4f((float) (wx - c.x), (float) (wy - c.y), (float) (wz - c.z), 1f));
        return new Vector4f(clip.x / clip.w, clip.y / clip.w, clip.z / clip.w, clip.w);
    }

    @Test
    void reprojectionMovesWorldPointsLikeARealRender() {
        Random r = new Random(5);
        for (int k = 0; k < 500; k++) {
            // Far from the origin, as in a real world.
            double ox = 30_000_000 * (r.nextDouble() - 0.5);
            FgMath.Cam a = cam(ox, 70, -12_345.5, r.nextFloat() * 360 - 180, r.nextFloat() * 120 - 60, 0);
            FgMath.Cam b = cam(ox + r.nextDouble() - 0.5, 70 + r.nextDouble() * 0.3, -12_345.5 + r.nextDouble() - 0.5,
                    a.yaw + (r.nextFloat() - 0.5f) * 8, a.pitch + (r.nextFloat() - 0.5f) * 8, 1);
            double wx = a.x + (r.nextDouble() - 0.5) * 40;
            double wy = a.y + (r.nextDouble() - 0.5) * 20;
            double wz = a.z + (r.nextDouble() - 0.5) * 40;
            Vector4f na = ndc(a, wx, wy, wz);
            Vector4f nb = ndc(b, wx, wy, wz);
            if (na.w <= 0.1f || nb.w <= 0.1f || Math.abs(na.x) > 1 || Math.abs(na.y) > 1) {
                continue;
            }
            Matrix4f m = FgMath.reprojection(a, b, new Matrix4f());
            Vector4f c = m.transform(new Vector4f(na.x, na.y, na.z, 1f));
            assertEquals(nb.x, c.x / c.w, 2e-3, "x");
            assertEquals(nb.y, c.y / c.w, 2e-3, "y");
            assertEquals(nb.z, c.z / c.w, 1e-4, "depth");
        }
    }

    @Test
    void cameraAtTimeInterpolatesAndExtrapolates() {
        FgMath.Cam a = cam(0, 64, 0, 170, 10, 1_000_000_000L);
        FgMath.Cam b = cam(1, 64, 0, -170, 20, 1_100_000_000L); // crosses the -180/180 seam: +20 degrees
        FgMath.Cam mid = FgMath.at(a, b, 1_050_000_000L, new FgMath.Cam());
        assertEquals(0.5, mid.x, 1e-9);
        assertEquals(180f, Math.abs(mid.yaw), 1e-3);
        assertEquals(15f, mid.pitch, 1e-4);
        FgMath.Cam ext = FgMath.at(a, b, 1_150_000_000L, new FgMath.Cam());
        assertEquals(1.5, ext.x, 1e-9);
        assertEquals(-160f, (float) FgMath.wrap(ext.yaw), 1e-3);
    }

    @Test
    void slotsSplitTheIntervalEvenly() {
        long[] s2 = FgMath.slots(1000, 16_000_000.0, 2);
        assertEquals(1, s2.length);
        assertEquals(8_001_000L, s2[0]);
        long[] s4 = FgMath.slots(0, 40_000_000.0, 4);
        assertEquals(3, s4.length);
        assertEquals(10_000_000L, s4[0]);
        assertEquals(30_000_000L, s4[2]);
        assertEquals(1_250L, FgMath.contentInterpolated(1000, 2000, 1, 4));
        assertEquals(5_500L, FgMath.contentExtrapolated(5000, 7000, 7500));
    }
}
