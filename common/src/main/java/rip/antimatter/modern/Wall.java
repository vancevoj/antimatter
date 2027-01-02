package rip.antimatter.modern;

/**
 * Proof that a box is hidden from the eye by full blocks: some layer of blocks, one thick and strictly between the eye
 * and the box, is solid over the whole area where sight lines from the eye to the box cross it. Every line to any point
 * of the box goes through that layer, so it ends at a block in front. No layer found: no proof, the box counts as seen.
 *
 * <p>Tried are the layers next to the box and next to the eye, where the sight lines run closest together, and the
 * blocks on the line from the middle of the box to the eye. The walking sway moves the eye a little: {@code sway} is
 * how far at most, and the area grows by that much.
 */
public final class Wall {
    /** What is asked of the world: a full opaque block that is drawn. */
    public interface Blocks {
        boolean solid(int x, int y, int z);

        /** Whether all blocks of a piece of layer {@code i} across axis {@code a} are: from u0 to u1 along the next axis and from v0 to v1 along the one after it. */
        default boolean filled(int a, int i, int u0, int u1, int v0, int v1) {
            for (int u = u0; u <= u1; u++) for (int v = v0; v <= v1; v++) if (!(a == 0 ? solid(i, u, v) : a == 1 ? solid(v, i, u) : solid(u, v, i))) return false;
            return true;
        }
    }

    private static final int LAYERS = 6, STEPS = 128, TRIES = 6;
    private static final double EPS = 1.0E-4;
    /** The camera cuts away what is closer than its near plane (0.05 blocks, four times as much in the corners of a wide view): a wall that begins there is not drawn there. */
    private static final double NEAR = 0.2;
    /** Hints: which way the last proof went. */
    static final int NONE = 0, MIDDLE = 4;

    private final Blocks blocks;
    private final double[] eye = new double[3], lo = new double[3], hi = new double[3];
    private double sway;
    private int most;
    /** After a proof: the axis plus one (or {@link #MIDDLE}) and the layer. */
    int wonAxis, wonLayer;

    public Wall(Blocks blocks) {
        this.blocks = blocks;
    }

    /** @param most the largest area of a layer, in blocks, that is still looked at */
    public boolean hides(double ex, double ey, double ez, double sway, double x0, double y0, double z0, double x1, double y1, double z1, int most, int hintAxis, int hintLayer) {
        eye[0] = ex;
        eye[1] = ey;
        eye[2] = ez;
        lo[0] = x0;
        lo[1] = y0;
        lo[2] = z0;
        hi[0] = x1;
        hi[1] = y1;
        hi[2] = z1;
        this.sway = sway;
        this.most = most;
        wonAxis = NONE;
        if (blocks.solid(floor(ex), floor(ey), floor(ez))) return false; // looks out from inside a block
        if (hintAxis == MIDDLE && middle()) return true;
        if (hintAxis > NONE && hintAxis < MIDDLE && between(hintAxis - 1, hintLayer) && layer(hintAxis - 1, hintLayer)) return won(hintAxis, hintLayer);
        for (int a = 0; a < 3; a++) {
            boolean low = eye[a] + sway < lo[a];
            if (!low && !(eye[a] - sway > hi[a])) continue;
            int from = low ? ceil(eye[a] + sway + NEAR) : ceil(hi[a]), to = (low ? floor(lo[a]) : floor(eye[a] - sway - NEAR)) - 1;
            for (int n = 0; n < LAYERS && from + n <= to; n++) {
                int i = low ? to - n : from + n;
                if (layer(a, i)) return won(a + 1, i);
            }
            for (int n = 0; n < LAYERS && from + LAYERS + n <= to; n++) {
                int i = low ? from + n : to - n;
                if (layer(a, i)) return won(a + 1, i);
            }
        }
        return hintAxis != MIDDLE && middle();
    }

    private boolean won(int axis, int layer) {
        wonAxis = axis;
        wonLayer = layer;
        return true;
    }

    private boolean between(int a, int i) {
        return eye[a] + sway < lo[a] ? i >= eye[a] + sway + NEAR && i + 1 <= lo[a] : eye[a] - sway > hi[a] && i >= hi[a] && i + 1 <= eye[a] - sway - NEAR;
    }

    /** A wall somewhere in the middle: every full block on the line from the box to the eye is tried as a part of it. */
    private boolean middle() {
        double cx = (lo[0] + hi[0]) * 0.5, cy = (lo[1] + hi[1]) * 0.5, cz = (lo[2] + hi[2]) * 0.5;
        double dx = eye[0] - cx, dy = eye[1] - cy, dz = eye[2] - cz;
        int x = floor(cx), y = floor(cy), z = floor(cz), ex = floor(eye[0]), ey = floor(eye[1]), ez = floor(eye[2]);
        int sx = dx > 0 ? 1 : -1, sy = dy > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
        double stepX = dx == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dx), stepY = dy == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dy), stepZ = dz == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dz);
        double tx = dx == 0 ? stepX : (sx > 0 ? x + 1 - cx : cx - x) * stepX, ty = dy == 0 ? stepY : (sy > 0 ? y + 1 - cy : cy - y) * stepY, tz = dz == 0 ? stepZ : (sz > 0 ? z + 1 - cz : cz - z) * stepZ;
        int tries = 0;
        for (int step = 0; step < STEPS; step++) {
            if (tx <= ty && tx <= tz) {
                x += sx;
                tx += stepX;
            } else if (ty <= tz) {
                y += sy;
                ty += stepY;
            } else {
                z += sz;
                tz += stepZ;
            }
            if (x == ex && y == ey && z == ez) return false;
            if (!blocks.solid(x, y, z)) continue;
            if (++tries > TRIES) return false;
            for (int a = 0; a < 3; a++) {
                int i = a == 0 ? x : a == 1 ? y : z;
                if (between(a, i) && layer(a, i)) return won(MIDDLE, 0);
            }
        }
        return false;
    }

    /** Every block of layer {@code i} across axis {@code a} that a sight line to the box can cross is solid. */
    private boolean layer(int a, int i) {
        int u = (a + 1) % 3, v = (a + 2) % 3;
        // How far along the way a line can be when it is inside the layer: least and most. Both ends of the way may lie anywhere in their boxes.
        boolean low = eye[a] < lo[a];
        double near = low ? (i - (eye[a] + sway)) / (hi[a] - (eye[a] + sway)) : ((eye[a] - sway) - (i + 1)) / ((eye[a] - sway) - lo[a]);
        double far = low ? (i + 1 - (eye[a] - sway)) / (lo[a] - (eye[a] - sway)) : ((eye[a] + sway) - i) / ((eye[a] + sway) - hi[a]);
        int u0 = floor(reach(eye[u] - sway, lo[u], near, far, false) - EPS), u1 = floor(reach(eye[u] + sway, hi[u], near, far, true) + EPS);
        int v0 = floor(reach(eye[v] - sway, lo[v], near, far, false) - EPS), v1 = floor(reach(eye[v] + sway, hi[v], near, far, true) + EPS);
        if ((long) (u1 - u0 + 1) * (v1 - v0 + 1) > most) return false;
        return blocks.filled(a, i, u0, u1, v0, v1);
    }

    private static double reach(double eye, double edge, double near, double far, boolean upper) {
        return eye + (edge > eye == upper ? far : near) * (edge - eye);
    }

    static int floor(double d) {
        return (int) Math.floor(d);
    }

    static int ceil(double d) {
        return (int) Math.ceil(d);
    }
}
