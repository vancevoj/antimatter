package ee.vance.antimatter.fg;

import ee.vance.antimatter.drc.WarpMath;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * Pure math of frame generation. No game classes, unit tested.
 *
 * <p>Minecraft renders the world relative to the camera: a vertex at world position X is drawn at
 * {@code clip = P * V * (X - cam)}, V a pure rotation. A pixel of source frame s with depth d therefore sits at the
 * camera-relative position {@code R_s = (P_s V_s)^-1 ndc_s}. Seen from a target camera t at time tau:
 * <pre>
 *   static world:  clip_t = P_t V_t (R_s + cam_s - cam_t)                    = A_st * ndc_s
 *   entity pixel:  clip_t = A_st * ndc_s + P_t V_t (v * (tau - c_s), 0)       (v: the entity's world velocity)
 * </pre>
 * {@code A_st = M_t * T(cam_s - cam_t) * M_s^-1} with {@code M = P V}. The camera difference is taken in double and
 * only then turned into float, so it stays exact far from the origin.
 */
public final class FgMath {
    private FgMath() {
    }

    /** One real frame's camera: position (world, double), angles as Camera sets them, projection, content time. */
    public static final class Cam {
        public double x;
        public double y;
        public double z;
        public float yaw;
        public float pitch;
        public float roll;
        public final Matrix4f projection = new Matrix4f();
        /** The instant the frame's motion shows (System.nanoTime epoch). */
        public long time;

        public Cam set(Cam o) {
            x = o.x;
            y = o.y;
            z = o.z;
            yaw = o.yaw;
            pitch = o.pitch;
            roll = o.roll;
            projection.set(o.projection);
            time = o.time;
            return this;
        }

        /** M = P * V: camera-relative world position to clip space. */
        public Matrix4f viewProjection(Matrix4f dst) {
            Quaternionf q = WarpMath.cameraRotation(yaw, pitch, roll, new Quaternionf());
            Matrix4f view = new Matrix4f().rotation(q.conjugate());
            return dst.set(projection).mul(view);
        }
    }

    /** {@code A_st}: source NDC (with depth) to target clip space, for the static world. */
    public static Matrix4f reprojection(Cam src, Cam dst, Matrix4f out) {
        Matrix4f ms = src.viewProjection(new Matrix4f());
        Matrix4f mt = dst.viewProjection(new Matrix4f());
        float dx = (float) (src.x - dst.x);
        float dy = (float) (src.y - dst.y);
        float dz = (float) (src.z - dst.z);
        return out.set(mt).translate(dx, dy, dz).mul(ms.invert());
    }

    /**
     * The camera at time {@code tau} from two real frames {@code a} (older) and {@code b}: linear in time for
     * position and angles. Between them that is interpolation; after {@code b} it is extrapolation at constant
     * velocity. Projection is {@code b}'s (or {@code a}'s when tau is closer to it).
     */
    public static Cam at(Cam a, Cam b, long tau, Cam out) {
        double span = b.time - a.time;
        double f = span <= 0 ? 1.0 : (tau - a.time) / span;
        out.x = a.x + (b.x - a.x) * f;
        out.y = a.y + (b.y - a.y) * f;
        out.z = a.z + (b.z - a.z) * f;
        out.yaw = (float) (a.yaw + wrap(b.yaw - a.yaw) * f);
        out.pitch = (float) Math.max(-90.0, Math.min(90.0, a.pitch + (b.pitch - a.pitch) * f));
        out.roll = (float) (a.roll + (b.roll - a.roll) * f);
        out.projection.set(f < 0.5 ? a.projection : b.projection);
        out.time = tau;
        return out;
    }

    /** Shortest signed angle difference in degrees. */
    public static double wrap(double d) {
        d = d % 360.0;
        if (d > 180) {
            d -= 360;
        } else if (d < -180) {
            d += 360;
        }
        return d;
    }

    /**
     * Display times of the generated frames after a real present at {@code present}: {@code n - 1} frames spaced
     * by {@code interval / n} (2x: one in the middle, 4x: three).
     */
    public static long[] slots(long present, double interval, int n) {
        long[] r = new long[Math.max(0, n - 1)];
        for (int i = 1; i < n; i++) {
            r[i - 1] = present + (long) (interval * i / n);
        }
        return r;
    }

    /**
     * Content time of a generated frame. Extrapolation: the newest real frame's content time plus how long after its
     * present this frame is shown, so motion advances with the display. Interpolation: between the two real frames,
     * {@code i / n} of the way.
     */
    public static long contentExtrapolated(long newestContent, long newestPresent, long shownAt) {
        return newestContent + (shownAt - newestPresent);
    }

    public static long contentInterpolated(long olderContent, long newerContent, int i, int n) {
        return olderContent + (long) ((newerContent - olderContent) * (double) i / n);
    }
}
