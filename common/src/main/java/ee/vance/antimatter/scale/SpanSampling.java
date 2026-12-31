package ee.vance.antimatter.scale;

/**
 * When the render scale's GPU timers run. Each timed frame writes two timestamp queries per span (each one waits for
 * the work before it to finish on the GPU) and polls an older result, which makes a threaded driver (Mesa glthread,
 * NVIDIA threaded optimisation) wait for its worker. At 100 percent none of this runs, so timing every scaled frame
 * added a fixed cost to exactly the frames the scale should make cheaper.
 *
 * <p>Default: no timers until {@code /antimatter scale} asks for its numbers, then one frame in {@link #ARMED_EVERY}.
 * Timing changes no pixel.
 */
final class SpanSampling {
    static final int ARMED_EVERY = 30;
    private static volatile boolean armed;

    private SpanSampling() {
    }

    /** Status commands call this: timing starts with the next scaled frame. */
    static void arm() {
        armed = true;
    }

    static boolean armed() {
        return armed;
    }

    /** Whether frame (or pass) number {@code n} is timed. */
    static boolean due(long n) {
        return due(n, armed);
    }

    /** The rule, free of static state (tests). */
    static boolean due(long n, boolean armed) {
        int every = armed ? ARMED_EVERY : 0;
        return every > 0 && n % every == 0;
    }
}
