package ee.vance.antimatter.drc;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Pure math of the display-rate camera. No game classes, unit tested.
 *
 * <p>A first-person camera turns about the eye. A pure turn maps the old image onto the new one by a 3x3 homography
 * that does not depend on depth: for a new pixel at NDC (x, y) the view ray is P^-1 (x, y, 1), the same ray in the old
 * view is R0 R1^T times it, and projecting it gives the old pixel. P is the projective part of the frame's projection
 * (rows x, y, w; columns x, y, z), so view bobbing rotation, nausea distortion and zoom are included. Only the
 * translation column is dropped (view bobbing's sub-block eye offset): exact without bobbing, a sub-pixel parallax
 * error with it.
 */
public final class WarpMath {
    private static final float DEG = (float) (Math.PI / 180.0);

    private WarpMath() {
    }

    /** The camera rotation exactly as {@code Camera.setRotation} builds it. */
    public static Quaternionf cameraRotation(float yaw, float pitch, float roll, Quaternionf dst) {
        return dst.rotationYXZ((float) Math.PI - yaw * DEG, -pitch * DEG, -roll * DEG);
    }

    /** View matrix (world direction to view direction) of a camera rotation, as GameRenderer.renderLevel makes it. */
    public static Matrix3f view(Quaternionf cameraRotation, Matrix3f dst) {
        return dst.rotation(new Quaternionf(cameraRotation).conjugate());
    }

    /** Projective 3x3 part of a 4x4 projection: maps a view direction to (x_clip, y_clip, w_clip). */
    public static Matrix3f projective(Matrix4f m, Matrix3f dst) {
        // Matrix3f.set takes column-major values: column 0 is (row x, row y, row w) of the 4x4's column 0.
        return dst.set(m.m00(), m.m01(), m.m03(), m.m10(), m.m11(), m.m13(), m.m20(), m.m21(), m.m23());
    }

    /**
     * Maps a pixel of the new view, as homogeneous NDC (x, y, 1), to the old view's homogeneous NDC. Divide by z to get
     * the old NDC; z <= 0 means the ray points behind the old camera.
     */
    public static Matrix3f inverseWarp(Matrix4f projection, float yaw0, float pitch0, float roll0, float yaw1, float pitch1,
                                       float roll1, Matrix3f dst) {
        Matrix3f p = projective(projection, new Matrix3f());
        Matrix3f pInv = new Matrix3f(p).invert();
        Matrix3f v0 = view(cameraRotation(yaw0, pitch0, roll0, new Quaternionf()), new Matrix3f());
        Matrix3f v1 = view(cameraRotation(yaw1, pitch1, roll1, new Quaternionf()), new Matrix3f());
        // v_old = V0 * V1^T * v_new
        Matrix3f r = v0.mul(v1.transpose(new Matrix3f()), new Matrix3f());
        return p.mul(r, dst).mul(pInv);
    }

    /** Old-view NDC for a new-view NDC, or null when the ray is behind the old camera. */
    public static float[] apply(Matrix3f inverseWarp, float x, float y) {
        Vector3f h = inverseWarp.transform(new Vector3f(x, y, 1f));
        if (h.z <= 1e-6f) {
            return null;
        }
        return new float[]{h.x / h.z, h.y / h.z};
    }

    /**
     * Share of the screen whose old-view source lies outside the old image (edge reveals), sampled on a grid.
     */
    public static double revealed(Matrix3f inverseWarp, int gx, int gy) {
        int out = 0;
        Vector3f h = new Vector3f();
        for (int j = 0; j < gy; j++) {
            float y = -1f + (2f * j + 1f) / gy;
            for (int i = 0; i < gx; i++) {
                float x = -1f + (2f * i + 1f) / gx;
                inverseWarp.transform(h.set(x, y, 1f));
                if (h.z <= 1e-6f) {
                    out++;
                    continue;
                }
                float sx = h.x / h.z;
                float sy = h.y / h.z;
                if (sx < -1f || sx > 1f || sy < -1f || sy > 1f) {
                    out++;
                }
            }
        }
        return out / (double) (gx * gy);
    }

    /**
     * Degrees of yaw (or pitch) per mouse count, exactly as {@code MouseHandler.turnPlayer} and {@code Entity.turn}
     * compute it without cinematic camera: sensitivity curve, spyglass scaling, then 0.15.
     */
    public static double degreesPerCount(double sensitivity, boolean scoping) {
        double d2 = sensitivity * (double) 0.6F + (double) 0.2F;
        double d3 = d2 * d2 * d2;
        double d4 = d3 * 8.0;
        return scoping ? d3 : d4;
    }

    /** Yaw change for {@code counts} (float steps as in {@code Entity.turn}). */
    public static float turnDegrees(double counts, double perCount) {
        return (float) (counts * perCount) * 0.15F;
    }

    /** Pitch after a turn, clamped like {@code Entity.turn}. */
    public static float pitchAfter(float pitch, double counts, double perCount, boolean invert) {
        float f = (float) (counts * perCount * (invert ? -1 : 1)) * 0.15F;
        float p = pitch + f;
        return Math.max(-90f, Math.min(90f, p));
    }
}
