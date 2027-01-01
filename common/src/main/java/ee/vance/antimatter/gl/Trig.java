package ee.vance.antimatter.gl;

/** Sine and cosine for model and camera matrices. */
public final class Trig {
    private static final double TWO_OVER_PI = 2 / Math.PI, HALF_PI = Math.PI / 2;

    private Trig() {
    }

    public static float sin(double x) {
        if (!(Math.abs(x) < 1e5)) return (float) Math.sin(x);
        long q = Math.round(x * TWO_OVER_PI);
        double r = x - q * HALF_PI;
        // Subtracting rounded multiples of pi/2 can lose the entire remainder.
        // An exact zero also makes Forge reject signs with infinite render bounds.
        if (q != 0 && (q & 1) == 0 && Math.abs(r) < 1e-6) return (float) Math.sin(x);
        double v = (q & 1) == 0 ? s(r) : c(r);
        return (float) ((q & 2) == 0 ? v : -v);
    }

    public static float cos(double x) {
        if (!(Math.abs(x) < 1e5)) return (float) Math.cos(x);
        long q = Math.round(x * TWO_OVER_PI);
        double r = x - q * HALF_PI;
        if ((q & 1) != 0 && Math.abs(r) < 1e-6) return (float) Math.cos(x);
        double v = (q & 1) == 0 ? c(r) : s(r);
        return (float) (((q + 1) & 2) == 0 ? v : -v);
    }

    /** Series up to the eleventh power: less than 1e-10 off between -45 and 45 degrees. */
    private static double s(double r) {
        double z = r * r;
        return r + r * z * (-1.0 / 6 + z * (1.0 / 120 + z * (-1.0 / 5040 + z * (1.0 / 362880 - z / 39916800))));
    }

    private static double c(double r) {
        double z = r * r;
        return 1 + z * (-0.5 + z * (1.0 / 24 + z * (-1.0 / 720 + z * (1.0 / 40320 + z * (-1.0 / 3628800 + z / 479001600)))));
    }
}
