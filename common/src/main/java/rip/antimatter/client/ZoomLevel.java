package rip.antimatter.client;

/** How close the zoom is. No game classes. */
final class ZoomLevel {
    static final double START = 4, LEAST = 1, MOST = 50, STEP = 1.2;
    /** After this time about two thirds of a turn of the wheel are done. */
    private static final double EASE = 40e6;

    private double target = LEAST, now = LEAST;
    private long last;
    private boolean was;

    void frame(boolean on, boolean scroll, long nanos) {
        if (!was) target = LEAST; // the key alone does nothing with Scroll, only the wheel does
        double goal = scroll ? target : START;
        if (!was || !on || !scroll) now = goal; // at once, as the key itself
        else now = goal + (now - goal) * Math.exp(-rip.antimatter.early.Old.clamp(nanos - last, 0, 1_000_000_000L) / EASE);
        if (Math.abs(now - goal) < goal * 0.0005) now = goal;
        was = on;
        last = nanos;
    }

    void wheel(double turned) {
        target = rip.antimatter.early.Old.clamp(target * Math.pow(STEP, rip.antimatter.early.Old.clamp(turned, -5, 5)), LEAST, MOST);
    }

    double level() {
        return now;
    }

    double fov(double game) {
        return game / now;
    }
}
