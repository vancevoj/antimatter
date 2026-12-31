package ee.vance.antimatter.terrain;

/**
 * terrain.faceSkip: which facing bins of a section layer can face the eye, and the proof that a decision made at one eye
 * is the same at another (Occlusion's face pass keeps a section's decisions while it holds).
 */
final class FaceBins {
    static final int BOUNDS = FaceBands.DIRECTIONS;

    private FaceBins() {
    }

    /** Bins (bit per bin, bin 0 always) of a section layer with these planes that can face the eye. */
    static int visible(float[] planes, int x, int y, int z, double ex, double ey, double ez) {
        return visible(planes, x, y, z, ex, ey, ez, true);
    }

    static int visible(float[] planes, int x, int y, int z, double ex, double ey, double ez, boolean detailed) {
        double rx = ex - x;
        double ry = ey - y;
        double rz = ez - z;
        // the decision holds while the eye stays within FACE_SLACK of this one (see build): twice that as extra margin,
        // plus what the distance term can grow over such a move
        double margin = margin(x, y, z, ex, ey, ez);
        if (planes.length == FaceBands.BINS) {
            return FaceBands.visible(planes, rx, ry, rz, margin, detailed);
        }
        int vis = 1;
        for (int b = 1; b < MeshPrep.BINS; b++) {
            double e = b <= 2 ? ry : b <= 4 ? rz : rx;
            boolean v = (b & 1) == 0 ? e > planes[b] - margin : e < planes[b] + margin;
            if (v) {
                vis |= 1 << b;
            }
        }
        if (planes.length == FaceBands.DIRECTIONS + 1) {
            vis |= detailed ? FaceBands.cards(planes, rx, rz, margin) : 0x780;
        }
        return vis;
    }

    /** visibleBins' margin for a section at this eye (one formula for the decision and the proof that it holds). */
    static double margin(int x, int y, int z, double ex, double ey, double ez) {
        double rx = ex - x;
        double ry = ey - y;
        double rz = ez - z;
        double dist = Math.sqrt((rx - 8) * (rx - 8) + (ry - 8) * (ry - 8) + (rz - 8) * (rz - 8));
        return Terrain.FACING_MARGIN + dist * 4e-4 + 2 * Occlusion.FACE_SLACK + 0.002;
    }

    /**
     * Whether every bin decision of visibleBins for a section at (x, y, z) whose finite planes lie within the bounds
     * starting at {@code b[o]} is the same at eye A and eye B. On each axis both eyes lie beyond the
     * planes' extremes plus the larger of the two margins, on the same side. Bins without a finite plane never face the
     * eye at all.
     */
    static boolean same(int x, int y, int z, float[] b, int o, double ax, double ay, double az, double bx, double by, double bz) {
        return same(x, y, z, b, o, ax, ay, az, bx, by, bz, BOUNDS);
    }

    static boolean same(int x, int y, int z, float[] b, int o, double ax, double ay, double az,
                        double bx, double by, double bz, int width) {
        double m = Math.max(margin(x, y, z, ax, ay, az), margin(x, y, z, bx, by, bz));
        return sameSide(ay - y, by - y, b[o], b[o + 1], m) && sameSide(az - z, bz - z, b[o + 2], b[o + 3], m)
                && sameSide(ax - x, bx - x, b[o + 4], b[o + 5], m)
                && (width == 6 || (sameSide((ax - x) - (az - z), (bx - x) - (bz - z), b[o + 6], b[o + 7], 2 * m)
                        && sameSide((ax - x) + (az - z), (bx - x) + (bz - z), b[o + 8], b[o + 9], 2 * m)));
    }

    private static boolean sameSide(double ea, double eb, float lo, float hi, double m) {
        if (lo > hi) {
            return true;
        }
        double top = hi + m;
        double bot = lo - m;
        return ea > top && eb > top || ea < bot && eb < bot;
    }

    static void clear(float[] b) {
        for (int k = 0; k < b.length; k += 2) {
            b[k] = Float.POSITIVE_INFINITY;
            b[k + 1] = Float.NEGATIVE_INFINITY;
        }
    }

    /** Widens the low and high bounds on Y, Z, X and, when enabled, X-Z and X+Z. */
    static void widen(float[] b, float[] planes) {
        for (int bin = 1; bin < planes.length; bin++) {
            float v = planes[bin];
            if (Float.isInfinite(v) || Float.isNaN(v)) {
                continue;
            }
            int k = ((bin - 1) % FaceBands.DIRECTIONS) & ~1;
            if (v < b[k]) {
                b[k] = v;
            }
            if (v > b[k + 1]) {
                b[k + 1] = v;
            }
        }
    }
}
