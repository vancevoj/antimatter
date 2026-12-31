package ee.vance.antimatter.cull;

import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Root cause of the freeze in a very thin window (fixes.FrustumOffsetMixin): vanilla's
 * Frustum.offsetToFullyIncludeCameraCube walks the camera back until its 8 block cube fits in the frustum. This repeats
 * that walk with JOML as vanilla does it.
 */
class FrustumOffsetTest {
    private static final int GUARD = 1024;

    /** Steps vanilla's walk takes, or -1 when it has not ended after {@code limit} steps. */
    private static int steps(float aspect, float pitchDeg, double camX, double camY, double camZ, int limit) {
        Matrix4f proj = new Matrix4f().perspective((float) Math.toRadians(70), aspect, 0.05f, 768f);
        Matrix4f view = new Matrix4f().rotateX((float) Math.toRadians(pitchDeg)).rotateY((float) Math.toRadians(180));
        FrustumIntersection fi = new FrustumIntersection(new Matrix4f(proj).mul(view));
        Vector3f forward = new Vector3f(0, 0, 1);
        new Matrix4f(view).invert().transformDirection(forward);
        forward.negate();
        int offset = 8;
        double x0 = Math.floor(camX / offset) * offset, y0 = Math.floor(camY / offset) * offset, z0 = Math.floor(camZ / offset) * offset;
        double x1 = Math.ceil(camX / offset) * offset, y1 = Math.ceil(camY / offset) * offset, z1 = Math.ceil(camZ / offset) * offset;
        for (int n = 0; n <= limit; n++) {
            if (fi.intersectAab((float) (x0 - camX), (float) (y0 - camY), (float) (z0 - camZ), (float) (x1 - camX), (float) (y1 - camY),
                    (float) (z1 - camZ)) == FrustumIntersection.INSIDE) {
                return n;
            }
            camX -= forward.x * 4f;
            camY -= forward.y * 4f;
            camZ -= forward.z * 4f;
        }
        return -1;
    }

    @Test
    void ordinaryWindowsNeedFewSteps() {
        for (float aspect : new float[]{16f / 9f, 4f / 3f, 1f, 9f / 16f, 1f / 10f, 1f / 40f, 40f}) {
            int n = steps(aspect, 20, -39.5, 130.3, 0.5, 100_000);
            assertTrue(n >= 0 && n <= GUARD, "aspect " + aspect + " took " + n + " steps");
        }
    }

    @Test
    void thinWindowNeverEnds() {
        // 2x900 pixels: the walk does not end in 100000 steps (the game froze here before the guard).
        assertTrue(steps(2f / 900f, 20, -39.5, 130.3, 0.5, 100_000) < 0 || steps(2f / 900f, 20, -39.5, 130.3, 0.5, 100_000) > GUARD);
    }
}
