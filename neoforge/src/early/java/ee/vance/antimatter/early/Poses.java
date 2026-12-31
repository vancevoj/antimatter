package ee.vance.antimatter.early;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The two moving parts of the title screen, computed with the same JOML calls in the same order as the game, so the
 * floats come out bit for bit the same (checked against the recorded values when a scene is recorded).
 */
public final class Poses {
    private static final float[] SIN = new float[65536];

    static {
        for (int i = 0; i < SIN.length; i++) {
            SIN[i] = (float) Math.sin((double) i * Math.PI * 2.0 / 65536.0);
        }
    }

    private Poses() {
    }

    /** Model view matrix of panorama pass {@code j} (CubeMap.render): rotationX(pi), jitter, pitch, yaw. */
    public static Matrix4f panorama(int j, float pitch, float yaw) {
        float f = ((float) (j % 2) / 2.0F - 0.5F) / 256.0F;
        float f1 = ((float) (j / 2) / 2.0F - 0.5F) / 256.0F;
        Matrix4f m = new Matrix4f();
        m.rotationX((float) Math.PI);
        m.translate(f, f1, 0.0F);
        m.rotateX(pitch * (float) (Math.PI / 180.0));
        m.rotateY(yaw * (float) (Math.PI / 180.0));
        return m;
    }

    /** The splash text pose at a given millisecond clock (SplashRenderer.render). */
    public static Matrix4f splash(float[] base, int screenWidth, int fontWidth, long millis) {
        Matrix4f m = new Matrix4f().set(base);
        m.translate((float) screenWidth / 2.0F + 123.0F, 69.0F, 0.0F);
        m.rotate(new Quaternionf().rotationZ(-20.0F * (float) (Math.PI / 180.0)));
        float f = 1.8F - Math.abs(sin((float) (millis % 1000L) / 1000.0F * (float) (Math.PI * 2)) * 0.1F);
        f = f * 100.0F / (float) (fontWidth + 32);
        m.scale(f, f, f);
        return m;
    }

    static float sin(float value) {
        return SIN[(int) (value * 10430.378F) & 65535];
    }

    /**
     * Writes posed glyph positions into {@code out} (x, y, z per vertex). Local z 0 is the shadow, drawn with the pose
     * itself; any other z is the text, drawn with a copy of the pose translated by that z (Font.drawInternal).
     */
    public static void poseGlyphs(Matrix4f pose, float[] local, float[] out) {
        Matrix4f front = null;
        float frontZ = 0f;
        Vector3f v = new Vector3f();
        for (int i = 0; i + 2 < local.length; i += 3) {
            float z = local[i + 2];
            Matrix4f m = pose;
            if (z != 0f) {
                if (front == null || frontZ != z) {
                    front = new Matrix4f(pose).translate(0.0F, 0.0F, z);
                    frontZ = z;
                }
                m = front;
            }
            m.transformPosition(local[i], local[i + 1], 0.0F, v);
            out[i] = v.x;
            out[i + 1] = v.y;
            out[i + 2] = v.z;
        }
    }
}
