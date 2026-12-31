package ee.vance.antimatter.modern;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** What this frame's camera can see: the four side planes of the picture exactly as it is drawn, walking sway included. */
public final class View {
    private static final Matrix4f PROJECTION = new Matrix4f(), BOTH = new Matrix4f();
    private static boolean known;
    /** Four planes (x, y, z of length one) through the camera, and what a section's half size adds. */
    static final float[] PX = new float[4], PY = new float[4], PZ = new float[4], PD = new float[4];

    private View() {
    }

    /** The matrix the world is about to be drawn with. */
    public static void projection(Matrix4f m) {
        PROJECTION.set(m);
        known = true;
    }

    /** Projection and view together, as last taken. */
    static Matrix4f both() {
        return BOTH;
    }

    /** Works out the planes for sections whose content may reach {@code half} blocks from their middle. False: not known. */
    static boolean take(Matrix4fc view, float half) {
        if (!known) return false;
        known = false;
        Matrix4f m = PROJECTION.mul(view, BOTH);
        plane(0, m.m03() + m.m00(), m.m13() + m.m10(), m.m23() + m.m20(), m.m33() + m.m30(), half);
        plane(1, m.m03() - m.m00(), m.m13() - m.m10(), m.m23() - m.m20(), m.m33() - m.m30(), half);
        plane(2, m.m03() + m.m01(), m.m13() + m.m11(), m.m23() + m.m21(), m.m33() + m.m31(), half);
        plane(3, m.m03() - m.m01(), m.m13() - m.m11(), m.m23() - m.m21(), m.m33() - m.m31(), half);
        for (int i = 0; i < 4; i++) if (!(Math.abs(PX[i]) + Math.abs(PY[i]) + Math.abs(PZ[i]) > 0) || !Float.isFinite(PD[i])) return false;
        return true;
    }

    private static void plane(int i, float x, float y, float z, float d, float half) {
        float l = 1 / (float) Math.sqrt(x * x + y * y + z * z); // one block is one block: margins and angles can be compared
        PX[i] = x * l;
        PY[i] = y * l;
        PZ[i] = z * l;
        PD[i] = d * l + half * (Math.abs(PX[i]) + Math.abs(PY[i]) + Math.abs(PZ[i]));
    }
}
