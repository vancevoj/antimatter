package ee.vance.antimatter.land;

import java.util.Arrays;

/**
 * Land hides land. Going from near to far, every direction remembers how high the land before it reaches, as a slope seen from the eye.
 * A piece whose highest point is lower than that in all its directions is not drawn. Everything is reckoned with the eye
 * a few blocks away in any direction, so the answer holds until the next choice.
 */
final class LandHorizon {
    private static final int DIRECTIONS = 512;
    /** How far the eye may go before a new choice is made: along the ground, and up or down. */
    static final double ASIDE = 8, UP = 4;
    private final double[] slopes = new double[DIRECTIONS];
    private final double x, y, z;

    LandHorizon(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
        Arrays.fill(slopes, Double.NEGATIVE_INFINITY);
    }

    /**
     * @param low  the lowest top of the piece: that high it hides what is behind it
     * @param high its highest point
     * @return whether anything of it can be seen
     */
    boolean sees(double px, double pz, double width, double low, double high) {
        double x0 = px - x, z0 = pz - z, x1 = x0 + width, z1 = z0 + width;
        double nx = Math.max(0, Math.max(x0, -x1)), nz = Math.max(0, Math.max(z0, -z1)), near = Math.sqrt(nx * nx + nz * nz) - ASIDE * 1.5;
        if (near < 24) return true; // too close to say anything
        double fx = Math.max(Math.abs(x0), Math.abs(x1)), fz = Math.max(Math.abs(z0), Math.abs(z1)), far = Math.sqrt(fx * fx + fz * fz) + ASIDE * 1.5;
        double top = high - (y - UP), highest = top > 0 ? top / near : top / far;
        boolean seen = false;
        int[] over = between(x0 - ASIDE, z0 - ASIDE, x1 + ASIDE, z1 + ASIDE);
        for (int i = 0; i < over[1] && !seen; i++) seen = slopes[over[0] + i & DIRECTIONS - 1] < highest;
        double edge = low - 1 - (y + UP), hides = edge > 0 ? edge / far : edge / near;
        // Only directions that go through the middle of it, wherever the eye stands.
        if (width > 4 * ASIDE) {
            int[] through = between(x0 + ASIDE, z0 + ASIDE, x1 - ASIDE, z1 - ASIDE);
            for (int i = 1; i < through[1] - 1; i++) {
                int s = through[0] + i & DIRECTIONS - 1;
                slopes[s] = Math.max(slopes[s], hides);
            }
        }
        return seen;
    }

    /** First direction and how many. */
    private static int[] between(double x0, double z0, double x1, double z1) {
        double middle = LandWindow.turn((x0 + x1) / 2, (z0 + z1) / 2), least = 0, most = 0;
        for (int i = 0; i < 4; i++) {
            double d = LandWindow.turn((i & 1) == 0 ? x0 : x1, i < 2 ? z0 : z1) - middle;
            if (d > 2) d -= 4;
            if (d < -2) d += 4;
            least = Math.min(least, d);
            most = Math.max(most, d);
        }
        int from = (int) Math.floor((middle + least) * (DIRECTIONS / 4)), to = (int) Math.floor((middle + most) * (DIRECTIONS / 4));
        return new int[]{from, Math.min(DIRECTIONS, to - from + 1)};
    }
}
