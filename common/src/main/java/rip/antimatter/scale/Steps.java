package rip.antimatter.scale;

import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * The numbers of anti-aliasing over several frames: how far each frame's picture is moved, and where a point of this frame stood in the last one.
 * A frame is moved by less than a pixel, another way every time, so what is thinner than a pixel is met by some frames and missed by others, and
 * their mean is how much of the pixel it covers. No clock, no game and no graphics device in here.
 */
public final class Steps {
    /** So many places before they come around again. A smaller picture has fewer looks at each pixel of the window and needs more of them. */
    static final int FULL = 16, SMALL = 32;
    /** The mean goes over about so many seconds, whatever the frame rate is. */
    private static final double SPAN = .13;

    private final Matrix4d before = new Matrix4d(), now = new Matrix4d(), back = new Matrix4d();
    private double x, y, z;
    private boolean known;
    private int step;
    private float moveX, moveY;
    private double moved;

    /** The next frame's place, in pixels of its own picture, from -0.5 to 0.5. */
    public void next(boolean small) {
        step = (step + 1) % (small ? SMALL : FULL);
        moveX = halton(step + 1, 2) - .5f;
        moveY = halton(step + 1, 3) - .5f;
    }

    public float moveX() {
        return moveX;
    }

    public float moveY() {
        return moveY;
    }

    static float halton(int i, int base) {
        float f = 1, r = 0;
        for (; i > 0; i /= base) {
            f /= base;
            r += f * (i % base);
        }
        return r;
    }

    /** Moves everything this projection draws by the frame's place. It is done to the finished picture, so whatever else the matrix does (bobbing, nausea) stays. */
    public void move(Matrix4f projection, int width, int height) {
        float sx = 2 * moveX / width, sy = 2 * moveY / height;
        // The same as a translation from the left, without a matrix for it.
        projection.m00(projection.m00() + sx * projection.m03()).m10(projection.m10() + sx * projection.m13()).m20(projection.m20() + sx * projection.m23()).m30(projection.m30() + sx * projection.m33());
        projection.m01(projection.m01() + sy * projection.m03()).m11(projection.m11() + sy * projection.m13()).m21(projection.m21() + sy * projection.m23()).m31(projection.m31() + sy * projection.m33());
    }

    /**
     * From a place in this frame (x and y from 0 to 1, z as the depth has it) to the one of the last frame.
     *
     * @param projection the game's, before {@link #move}
     * @param zeroToOne  the depth is what the projection gives; otherwise that goes from -1 to 1
     * @return false: there is no last frame to speak of
     */
    public boolean frame(Matrix4fc projection, Matrix4fc turn, double x, double y, double z, boolean zeroToOne, Matrix4f to) {
        now.set(projection).mul(new Matrix4d(turn));
        double dx = x - this.x, dy = y - this.y, dz = z - this.z;
        // A jump of the eye, into another place or dimension: nothing of the last picture is of use.
        boolean ok = known && dx * dx + dy * dy + dz * dz < 64 * 64 && now.determinant() != 0;
        if (ok) {
            double half = zeroToOne ? 1 : .5, from = zeroToOne ? 0 : .5;
            back.identity().translate(.5, .5, from).scale(.5, .5, half).mul(before).translate(dx, dy, dz).mul(new Matrix4d(now).invert())
                    .translate(-1, -1, zeroToOne ? 0 : -1).scale(2, 2, zeroToOne ? 1 : 2);
            to.set(back);
            ok = to.isFinite();
            moved = dx * dx + dy * dy + dz * dz + difference(before, now);
        }
        before.set(now);
        this.x = x;
        this.y = y;
        this.z = z;
        known = true;
        return ok;
    }

    /** Neither the place nor the direction of the eye has changed since the last frame. */
    public boolean still() {
        return moved < 1e-9;
    }

    private static double difference(Matrix4d a, Matrix4d b) {
        double[] p = a.get(new double[16]), q = b.get(new double[16]);
        double s = 0;
        for (int i = 0; i < 16; i++) s += (p[i] - q[i]) * (p[i] - q[i]);
        return s;
    }

    public void forget() {
        known = false;
    }

    /** How much a new frame counts at least, by how long it took. */
    public static float share(double seconds, boolean still) {
        double a = 1 - Math.exp(-Math.max(0, seconds) / SPAN);
        return (float) (still ? rip.antimatter.plain.Old.clamp(a * .5, .02, .08) : rip.antimatter.plain.Old.clamp(a, .04, .2));
    }
}
