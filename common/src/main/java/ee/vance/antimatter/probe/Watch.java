package ee.vance.antimatter.probe;

/**
 * Whether anybody is looking at Antimatter's numbers. Probes, stats and counters that cost anything per frame or per
 * tick (timer queries, thread counters, timelines, sampling threads) run only while this is true: the F3 screen is
 * open, or an {@code /antimatter} command ran in the last 5 minutes. A first look after a quiet time starts collecting,
 * so its numbers fill in over the next seconds. Features never depend on it.
 */
public final class Watch {
    private static final long HOLD_NS = 300_000_000_000L;
    private static volatile long lookedAt = System.nanoTime() - 2 * HOLD_NS;
    /** F3 open, set by the client once per frame. */
    private static volatile boolean screen;
    /** Read on hot paths; refreshed once per frame on the client and once per tick on the server. */
    private static volatile boolean on;
    /** Counts each quiet-to-looking change, so collectors can drop data from before the quiet time. */
    private static volatile int session;

    private Watch() {
    }

    public static boolean on() {
        return on;
    }

    /** Changes every time looking starts again after a quiet time. */
    public static int session() {
        return session;
    }

    /** Someone asked for numbers (an /antimatter command): collect for the next 5 minutes. */
    public static void look() {
        lookedAt = System.nanoTime();
        set(true);
    }

    /** Client, once per frame: whether the F3 screen is open. */
    public static void frame(long now, boolean f3) {
        screen = f3;
        set(f3 || now - lookedAt < HOLD_NS);
    }

    /** Server thread, once per tick. */
    public static void tick(long now) {
        set(screen || now - lookedAt < HOLD_NS);
    }

    private static void set(boolean v) {
        if (v && !on) {
            session++;
        }
        on = v;
    }
}
