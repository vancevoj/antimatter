package rip.antimatter.land;

/**
 * The directions in which distant land can be seen at all. The game already finds out which chunk sections the eye can
 * reach through open air. Land lies behind the last of them, so where none of the outermost sections is reached (in a
 * cave, in a house, behind a hill close by) no land is drawn. The circle has 64 directions, one bit each.
 */
public final class LandWindow {
    public static final long ALL = -1L;

    private LandWindow() {
    }

    /** All directions under which a box lies, seen from 0, 0. */
    public static long over(double x0, double z0, double x1, double z1) {
        if (x0 <= 0 && x1 >= 0 && z0 <= 0 && z1 >= 0) return ALL;
        double middle = turn((x0 + x1) / 2, (z0 + z1) / 2), least = 0, most = 0;
        for (int i = 0; i < 4; i++) {
            double d = turn((i & 1) == 0 ? x0 : x1, i < 2 ? z0 : z1) - middle;
            if (d > 2) d -= 4;
            if (d < -2) d += 4;
            least = Math.min(least, d);
            most = Math.max(most, d);
        }
        int from = (int) Math.floor((middle + least) * 16), count = (int) Math.floor((middle + most) * 16) - from + 1;
        return count >= 64 ? ALL : Long.rotateLeft((1L << count) - 1, from);
    }

    /** What lies at a place, for {@link #empty}. */
    public interface Ground {
        /** There is no block from the sky to the bottom of the world. */
        boolean none(int x, int z);
    }

    /** The directions in which there is nothing at all at the edge of the real chunks, as between the islands of the End and around a skyblock: no section there says that one sees past it. */
    public static long empty(double x, double z, double edge, Ground ground) {
        long out = 0;
        for (int i = 0; i < 64; i++) {
            double angle = (i + .5) * Math.PI / 32, dx = Math.cos(angle) * edge, dz = Math.sin(angle) * edge;
            if (ground.none((int) Math.floor(x + dx), (int) Math.floor(z + dz))) out |= over(dx - 1, dz - 1, dx + 1, dz + 1);
        }
        return out;
    }

    /** The same with one more direction on both sides. */
    public static long wider(long directions) {
        return directions | Long.rotateLeft(directions, 1) | Long.rotateRight(directions, 1);
    }

    /** 0 to 4 once around: not an angle, but it grows the same way and needs no trigonometry. */
    static double turn(double x, double z) {
        double sum = Math.abs(x) + Math.abs(z);
        if (sum == 0) return 0;
        double t = x / sum;
        return z >= 0 ? 1 - t : 3 + t;
    }
}
