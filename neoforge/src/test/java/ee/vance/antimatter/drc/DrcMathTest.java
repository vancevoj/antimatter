package ee.vance.antimatter.drc;

import ee.vance.antimatter.frame.MouseResampler;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL14C;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The display-rate camera's math: warp homography, look model, layering algebra, resampler peek. */
class DrcMathTest {
    /** Projection like GameRenderer: perspective, then a view bobbing rotation (the translation is the known approximation). */
    static Matrix4f projection(float fovDeg, float aspect, boolean bobRotation) {
        Matrix4f m = new Matrix4f().perspective(fovDeg * (float) Math.PI / 180f, aspect, 0.05f, 512f);
        if (bobRotation) {
            m.rotateZ(0.012f).rotateX(0.02f);
        }
        return m;
    }

    /** NDC of a world direction seen by a camera (full 4x4 path, as the game renders it). */
    static float[] ndc(Matrix4f proj, float yaw, float pitch, float roll, Vector3f dir) {
        Quaternionf q = WarpMath.cameraRotation(yaw, pitch, roll, new Quaternionf());
        Matrix4f view = new Matrix4f().rotation(new Quaternionf(q).conjugate());
        Vector4f c = new Matrix4f(proj).mul(view).transform(new Vector4f(dir, 1f));
        if (c.w <= 0) {
            return null;
        }
        return new float[]{c.x / c.w, c.y / c.w};
    }

    @Test
    void warpMapsNewPixelsToWhereTheSameRayWasInTheOldFrame() {
        Random r = new Random(7);
        for (boolean bob : new boolean[]{false, true}) {
            Matrix4f proj = projection(70f, 16f / 9f, bob);
            for (int k = 0; k < 200; k++) {
                float yaw0 = r.nextFloat() * 360f - 180f;
                float pitch0 = r.nextFloat() * 160f - 80f;
                float yaw1 = yaw0 + (r.nextFloat() - 0.5f) * 10f;
                float pitch1 = Math.max(-90f, Math.min(90f, pitch0 + (r.nextFloat() - 0.5f) * 10f));
                Matrix3f h = WarpMath.inverseWarp(proj, yaw0, pitch0, 0f, yaw1, pitch1, 0f, new Matrix3f());
                // A world point far away (pure direction) and one close (rotation about the eye: depth must not matter).
                for (float dist : new float[]{0.3f, 1000f}) {
                    Vector3f dir = new Vector3f(r.nextFloat() - 0.5f, r.nextFloat() - 0.5f, r.nextFloat() - 0.5f).normalize().mul(dist);
                    float[] n1 = ndc(proj, yaw1, pitch1, 0f, dir);
                    float[] n0 = ndc(proj, yaw0, pitch0, 0f, dir);
                    if (n1 == null || n0 == null || Math.abs(n1[0]) > 1 || Math.abs(n1[1]) > 1) {
                        continue;
                    }
                    float[] mapped = WarpMath.apply(h, n1[0], n1[1]);
                    assertNotNull(mapped);
                    assertEquals(n0[0], mapped[0], 2e-4, "x, bob " + bob);
                    assertEquals(n0[1], mapped[1], 2e-4, "y, bob " + bob);
                }
            }
        }
    }

    @Test
    void zeroTurnIsIdentity() {
        Matrix4f proj = projection(90f, 1.5f, true);
        Matrix3f h = WarpMath.inverseWarp(proj, 33f, -12f, 0f, 33f, -12f, 0f, new Matrix3f());
        float[] p = WarpMath.apply(h, 0.25f, -0.7f);
        assertEquals(0.25f, p[0], 1e-5);
        assertEquals(-0.7f, p[1], 1e-5);
        assertEquals(0.0, WarpMath.revealed(h, 32, 18), 1e-9);
    }

    @Test
    void turningRightRevealsTheRightEdgeOnly() {
        Matrix4f proj = projection(70f, 16f / 9f, false);
        // yaw grows to the right in Minecraft (clockwise seen from above).
        Matrix3f h = WarpMath.inverseWarp(proj, 0f, 0f, 0f, 2f, 0f, 0f, new Matrix3f());
        float[] right = WarpMath.apply(h, 0.99f, 0f);
        float[] left = WarpMath.apply(h, -0.99f, 0f);
        assertTrue(right[0] > 1f, "right edge comes from outside the old frame");
        assertTrue(left[0] > -1f && left[0] < 1f, "left edge comes from inside");
        double rev = WarpMath.revealed(h, 64, 36);
        // 2 degrees of a ~102 degree horizontal FOV: a few percent of the screen.
        assertTrue(rev > 0.01 && rev < 0.06, "revealed " + rev);
    }

    @Test
    void lookModelMatchesVanilla() {
        // sensitivity 0.5 (default): d2 = 0.5, d4 = 1.0, so one count is 0.15 degrees.
        double per = WarpMath.degreesPerCount(0.5, false);
        assertEquals(1.0, per, 1e-6);
        assertEquals(0.15f * 10, WarpMath.turnDegrees(10, per), 1e-5);
        // Spyglass uses d3 = d4 / 8.
        assertEquals(per / 8, WarpMath.degreesPerCount(0.5, true), 1e-9);
        assertEquals(90f, WarpMath.pitchAfter(89f, 100, per, false), 0f);
        assertEquals(88.85f, WarpMath.pitchAfter(89f, 1, per, true), 1e-4);
    }

    @Test
    void layeringCatchesWhatCannotBeLayered() {
        assertNull(Layering.check(true, GL11C.GL_SRC_ALPHA, GL11C.GL_ONE_MINUS_SRC_ALPHA, GL14C.GL_FUNC_ADD, true, true, true));
        assertNull(Layering.check(false, GL11C.GL_ONE, GL11C.GL_ZERO, GL14C.GL_FUNC_ADD, true, true, true));
        assertNull(Layering.check(true, GL11C.GL_SRC_COLOR, GL11C.GL_ONE, GL14C.GL_FUNC_ADD, true, true, true), "glint");
        assertNotNull(Layering.check(true, GL11C.GL_ZERO, GL11C.GL_ONE_MINUS_SRC_COLOR, GL14C.GL_FUNC_ADD, true, true, true), "vignette");
        assertNotNull(Layering.check(true, GL11C.GL_ONE_MINUS_DST_COLOR, GL11C.GL_ONE_MINUS_SRC_COLOR, GL14C.GL_FUNC_ADD, true, true, true), "crosshair");
        assertNotNull(Layering.check(true, GL11C.GL_DST_COLOR, GL11C.GL_SRC_COLOR, GL14C.GL_FUNC_ADD, true, true, true), "crumbling");
        assertNotNull(Layering.check(true, GL11C.GL_ONE, GL11C.GL_ONE, GL14C.GL_FUNC_REVERSE_SUBTRACT, true, true, true));
        assertNotNull(Layering.check(true, GL11C.GL_ONE, GL11C.GL_ZERO, GL14C.GL_FUNC_ADD, true, false, true));
    }

    /**
     * The algebra the late latch relies on: draw random layerable HUD draws over a world W the vanilla way, and track
     * T in alpha the layered way. Then (1) the colour is identical, and (2) V + (W' - W) * T equals drawing the same
     * HUD over a different world W' the vanilla way. Real numbers, no rounding.
     */
    @Test
    void transmittanceInAlphaRecomposesAnyWorld() {
        int[][] modes = {
                {0, GL11C.GL_ONE, GL11C.GL_ZERO},
                {1, GL11C.GL_SRC_ALPHA, GL11C.GL_ONE_MINUS_SRC_ALPHA},
                {1, GL11C.GL_ONE, GL11C.GL_ONE_MINUS_SRC_ALPHA},
                {1, GL11C.GL_ONE, GL11C.GL_ONE},
                {1, GL11C.GL_SRC_ALPHA, GL11C.GL_ONE},
                {1, GL11C.GL_SRC_COLOR, GL11C.GL_ONE},
        };
        Random r = new Random(3);
        for (int trial = 0; trial < 2000; trial++) {
            double w = r.nextDouble();
            double w2 = r.nextDouble();
            double v = w;      // vanilla over W
            double v2 = w2;    // vanilla over W'
            double layered = w; // colour drawn with the mapped state
            double t = 1;       // alpha channel of the layered target
            int n = 1 + r.nextInt(6);
            for (int k = 0; k < n; k++) {
                int[] m = modes[r.nextInt(modes.length)];
                double s = r.nextDouble();
                double a = r.nextDouble();
                v = blend(m, s, a, v);
                v2 = blend(m, s, a, v2);
                int[] map = Layering.mapped(m[0] == 1, m[1], m[2], GL14C.GL_FUNC_ADD, Layering.SPECIAL_NONE);
                layered = factor(map[0], s, a) * s + factor(map[1], s, a) * layered;
                t = factor(map[2], s, a) * a + factor(map[3], s, a) * t;
            }
            assertEquals(v, layered, 1e-12, "colour unchanged");
            assertEquals(v2, v + (w2 - w) * t, 1e-12, "recomposed over another world");
        }
    }

    private static double blend(int[] m, double s, double a, double d) {
        if (m[0] == 0) {
            return s;
        }
        return factor(m[1], s, a) * s + factor(m[2], s, a) * d;
    }

    private static double factor(int f, double s, double a) {
        return switch (f) {
            case GL11C.GL_ZERO -> 0;
            case GL11C.GL_ONE -> 1;
            case GL11C.GL_SRC_ALPHA -> a;
            case GL11C.GL_ONE_MINUS_SRC_ALPHA -> 1 - a;
            case GL11C.GL_SRC_COLOR -> s;
            default -> throw new IllegalArgumentException("factor " + f);
        };
    }

    @Test
    void peekEqualsTakeWithoutTakingIt() {
        MouseResampler r = new MouseResampler();
        r.setMode(MouseResampler.Mode.ALWAYS);
        long t = 0;
        for (int i = 0; i < 40; i++) {
            t += 8_000_000L;
            r.add(t, 10, -3, 4_166_666.0);
        }
        double[] p = r.peek(t + 3_000_000L, new double[2]);
        double[] p2 = r.peek(t + 3_000_000L, new double[2]);
        assertEquals(p[0], p2[0], 0);
        double[] k = r.take(t + 3_000_000L);
        assertEquals(p[0], k[0], 1e-9);
        assertEquals(p[1], k[1], 1e-9);
        double[] after = r.peek(t + 3_000_000L, new double[2]);
        assertEquals(0, after[0], 1e-9);
    }
}
