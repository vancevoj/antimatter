package ee.vance.antimatter.terrain;

/**
 * Optional refinement of terrain.faceSkip. Each block of ten bits covers the five pairs of
 * directions Y, Z, X, X-Z and X+Z. Three bands plus the always drawn bit fit below bit 31,
 * which must stay clear because the store uses -1 to mark an absent list.
 */
final class FaceBands {
    static final boolean ENABLED = ee.vance.antimatter.core.Feature.FACE_BANDS.on();
    static final int DIRECTIONS = 10;
    static final int BINS = 1 + 3 * DIRECTIONS;
    private static final int AXIAL = 0x7e;

    private FaceBands() {}

    /** Local axis spans 0..16. The two diagonals span -16..16 and 0..32. */
    static int band(int direction, float plane) {
        float center = direction <= 6 ? 8 : direction <= 8 ? 0 : 16;
        float half = direction <= 6 ? 3 : 5;
        return direction + (plane < center - half ? 0 : plane < center + half ? DIRECTIONS : 2 * DIRECTIONS);
    }

    /**
     * A vertical card has precisely two XZ positions. Both triangles must have a clear winding.
     * Allow the small slope error from adding float model offsets to a section coordinate.
     * Other diagonals, slivers, twisted models and non-finite input remain unassigned.
     */
    static int card(float x0, float y0, float z0, float x1, float y1, float z1,
                    float x2, float y2, float z2, float x3, float y3, float z3) {
        // Opposite corners must be in different columns. Either adjacent edge can be vertical.
        boolean first = x0 == x1 && z0 == z1 && x2 == x3 && z2 == z3;
        boolean last = x0 == x3 && z0 == z3 && x2 == x1 && z2 == z1;
        if (!first && !last) return 0;
        if (!local(x0) || !local(x2) || !local(z0) || !local(z2)
                || !local(y0) || !local(y1) || !local(y2) || !local(y3)) return 0;
        double dx = (double) x2 - x0;
        double dz = (double) z2 - z0;
        double width = Math.abs(dz);
        if (width < 0.125 || Math.abs(Math.abs(dx) - width) > width / 65536.0) return 0;
        // X component of the cross products for triangles 012 and 230.
        double a = (first ? (double) y1 - y0 : (double) y1 - y2) * dz;
        double b = (first ? (double) y2 - y3 : (double) y0 - y3) * dz;
        if (Math.abs(a) < 0.015625 || Math.abs(b) < 0.015625 || (a > 0) != (b > 0)) return 0;
        return (dx * dz > 0 ? 7 : 9) + (a > 0 ? 1 : 0);
    }

    private static boolean local(float v) {
        return v >= -2 && v <= 18;
    }

    /**
     * With n the X sign, the signed side of a card is n * (X-X0 - dx/dz * (Z-Z0)).
     * Approximating dx/dz by +/-1 costs at most (distance + 10) / 65536, plus rounding
     * of the local plane. A cached eye can move FACE_SLACK independently along X and Z.
     * Twice the ordinary margin covers both motions, slope error and local rounding.
     */
    static int visible(float[] p, double x, double y, double z, double margin, boolean detailed) {
        int result = 1;
        for (int s = 0; s < BINS - 1; s += DIRECTIONS) {
            result |= pair(p, s + 1, y, margin);
            result |= pair(p, s + 3, z, margin);
            result |= pair(p, s + 5, x, margin);
            result |= pair(p, s + 7, x - z, 2 * margin);
            result |= pair(p, s + 9, x + z, 2 * margin);
        }
        return detailed ? result : coarse(result);
    }

    static int cards(float[] p, double x, double z, double margin) {
        return pair(p, 7, x - z, 2 * margin) | pair(p, 9, x + z, 2 * margin);
    }

    static int coarse(int result) {
        // When an existing mesh is drawn with a pack, keep all card directions and
        // give every axial band the union of the three ordinary facing decisions.
        int coarse = ((result | result >>> DIRECTIONS | result >>> (2 * DIRECTIONS)) & AXIAL) | 0x780;
        return 1 | coarse | coarse << DIRECTIONS | coarse << (2 * DIRECTIONS);
    }

    /** Zero selects the whole mesh. If no plane faces the eye, bin zero must be absent.
     * Selecting only that bin gives an empty index list with a patchable command slot. */
    static int selection(int visible, int present) {
        if (visible == present) return 0;
        return visible == 0 ? 1 : visible;
    }

    private static int pair(float[] planes, int neg, double eye, double margin) {
        int mask = eye < planes[neg] + margin ? 1 << neg : 0;
        return eye > planes[neg + 1] - margin ? mask | 1 << (neg + 1) : mask;
    }
}
