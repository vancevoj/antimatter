package ee.vance.antimatter.terrain;

import org.joml.Matrix4f;

/**
 * The center of projection of this frame's view, in camera-relative world coordinates. View bobbing and other camera
 * effects are applied to the matrices, so the true eye can sit a little off the camera position; back-face decisions
 * (facing groups) and occlusion depth must use this point, not the camera position.
 */
final class Eye {
    private Eye() {
    }

    /** Solves rows x, y and w of projection * view times (e, 1) = 0. Null if the matrices are degenerate. */
    static double[] center(Matrix4f proj, Matrix4f view) {
        Matrix4f m = new Matrix4f(proj).mul(view);
        // row r of m is (m0r, m1r, m2r, m3r) in JOML's column-major naming
        double a00 = m.m00(), a01 = m.m10(), a02 = m.m20(), b0 = -m.m30();
        double a10 = m.m01(), a11 = m.m11(), a12 = m.m21(), b1 = -m.m31();
        double a20 = m.m03(), a21 = m.m13(), a22 = m.m23(), b2 = -m.m33();
        double det = a00 * (a11 * a22 - a12 * a21) - a01 * (a10 * a22 - a12 * a20) + a02 * (a10 * a21 - a11 * a20);
        // Window-space area of a triangle has the sign of -det * dot(normal, eye - p): with det < 0 (every proper GL
        // perspective) counter-clockwise front faces are exactly those whose plane has the eye on its normal side.
        if (!(det < -1e-12) || !Double.isFinite(det)) {
            return null;
        }
        double x = (b0 * (a11 * a22 - a12 * a21) - a01 * (b1 * a22 - a12 * b2) + a02 * (b1 * a21 - a11 * b2)) / det;
        double y = (a00 * (b1 * a22 - a12 * b2) - b0 * (a10 * a22 - a12 * a20) + a02 * (a10 * b2 - b1 * a20)) / det;
        double z = (a00 * (a11 * b2 - b1 * a21) - a01 * (a10 * b2 - b1 * a20) + b0 * (a10 * a21 - a11 * a20)) / det;
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || Math.abs(x) + Math.abs(y) + Math.abs(z) > 64) {
            return null;
        }
        return new double[]{x, y, z};
    }
}
