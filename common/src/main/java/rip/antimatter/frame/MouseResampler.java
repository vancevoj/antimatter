package rip.antimatter.frame;

/**
 * Turns bursty mouse reports into motion that is continuous in time.
 *
 * <p>A 125 Hz mouse on a 240 Hz display delivers a report to about every second frame, so vanilla's camera turns
 * 0, 2, 0, 2 units per frame at a steady hand speed: half the frames freeze. Here each report is released linearly
 * over one report interval after it arrived, and every frame takes what was released up to its motion sample time.
 * At a steady hand speed every frame turns by the same amount, in whole counts: a player's view never turns by a part of one
 * in Minecraft, and servers look at that. Counts are conserved exactly: everything that
 * arrives is delivered, the cost is half a report interval of extra latency, and only when the mouse is slower than
 * the display or fast enough that the cost is under a millisecond (auto mode). Pure logic, no game classes, unit tested.
 */
public final class MouseResampler {
    private static final int CAP = 512;
    private static final long GAP_NS = 50_000_000L;

    private final long[] stamp = new long[CAP];
    private final double[] dx = new double[CAP];
    private final double[] dy = new double[CAP];
    private final double[] spread = new double[CAP];
    private final double[] given = new double[CAP];
    private int head;
    private int size;
    private double carryX;
    private double carryY;
    /** What is left of a count after the last take. Only for a mouse that reports whole ones, see {@link #parts}. */
    private double restX;
    private double restY;
    /** The mouse itself reports parts of a count (a window system that scales them): nothing is rounded then. */
    private boolean parts;

    private long lastTake = Long.MIN_VALUE;
    private long lastEst = Long.MIN_VALUE;
    private long lastSeen = Long.MIN_VALUE;

    // Report interval estimate from event rate during continuous motion.
    private final long[] rateStamps = new long[32];
    private int rateCount;
    private int rateHead;
    private double reportInterval;

    private final double[] out = new double[2];

    public enum Mode { AUTO, ALWAYS, OFF }

    private Mode mode = Mode.AUTO;
    private boolean spreading;

    public void setMode(Mode m) {
        this.mode = m;
    }

    /**
     * One raw report (already in vanilla's units) seen at {@code t}. When reports are only seen at frame polls, the
     * stamp is late by up to one poll interval; a phase tracker puts it back on the report grid: the estimate is the
     * previous estimate plus one report interval, clamped into [t - poll interval, t].
     */
    public void add(long t, double ddx, double ddy, double displayIntervalNs) {
        observeRate(t);
        if (ddx != Math.rint(ddx) || ddy != Math.rint(ddy)) parts = true;
        long est = t;
        if (lastEst != Long.MIN_VALUE && reportInterval > 0 && t - lastSeen < GAP_NS) {
            long predicted = lastEst + (long) reportInterval;
            long lo = t - (long) Math.max(0, displayIntervalNs);
            est = Math.max(lo, Math.min(t, predicted));
        }
        lastSeen = t;
        lastEst = est;
        t = est;
        double s = chooseSpread(displayIntervalNs);
        if (size == CAP) {
            // Only possible if nobody takes for a long time: hand the oldest report over unspread, counts conserved.
            carryX += dx[head] * (1.0 - given[head]);
            carryY += dy[head] * (1.0 - given[head]);
            head = (head + 1) % CAP;
            size--;
        }
        int i = (head + size) % CAP;
        stamp[i] = t;
        dx[i] = ddx;
        dy[i] = ddy;
        spread[i] = s;
        given[i] = 0;
        size++;
    }

    private double chooseSpread(double displayIntervalNs) {
        if (mode == Mode.OFF || reportInterval <= 0) {
            spreading = false;
            return 0;
        }
        // Auto: resample when it costs at most 1 ms of latency (half a report interval), or when the mouse delivers
        // fewer than 4 reports per frame, where vanilla's per-frame turn visibly wobbles.
        boolean want = mode == Mode.ALWAYS || reportInterval <= 2_000_000.0 || displayIntervalNs / reportInterval < 4.0;
        spreading = want;
        return want ? Math.min(reportInterval, 20_000_000.0) : 0;
    }

    private void observeRate(long t) {
        int last = (rateHead + rateStamps.length - 1) % rateStamps.length;
        if (rateCount > 0 && t - rateStamps[last] > GAP_NS) {
            rateCount = 0;
        }
        rateStamps[rateHead] = t;
        rateHead = (rateHead + 1) % rateStamps.length;
        if (rateCount < rateStamps.length) {
            rateCount++;
        }
        if (rateCount >= 8) {
            int oldest = (rateHead + rateStamps.length - rateCount) % rateStamps.length;
            double span = t - rateStamps[oldest];
            double est = span / (rateCount - 1);
            reportInterval = reportInterval <= 0 ? est : reportInterval + 0.2 * (est - reportInterval);
        }
    }

    /**
     * Everything released in (previous take, t]. Returns a shared array {dx, dy}.
     */
    public double[] take(long t) {
        double ox = carryX;
        double oy = carryY;
        carryX = 0;
        carryY = 0;
        if (lastTake != Long.MIN_VALUE && t < lastTake) {
            t = lastTake;
        }
        int done = 0;
        for (int k = 0; k < size; k++) {
            int i = (head + k) % CAP;
            double f1 = frac(t, stamp[i], spread[i]);
            double df = f1 - given[i];
            if (df > 0) {
                ox += dx[i] * df;
                oy += dy[i] * df;
                given[i] = f1;
            }
            if (f1 >= 1.0 && k == done) {
                done++;
            }
        }
        head = (head + done) % CAP;
        size -= done;
        lastTake = t;
        ox += restX;
        oy += restY;
        out[0] = parts ? ox : Math.rint(ox);
        out[1] = parts ? oy : Math.rint(oy);
        restX = ox - out[0];
        restY = oy - out[1];
        return out;
    }

    /**
     * What {@link #take(long)} would return for {@code t}, without taking it (the display-rate camera shows motion
     * the next frame will apply). Writes {dx, dy} into {@code dst}.
     */
    public double[] peek(long t, double[] dst) {
        double ox = carryX;
        double oy = carryY;
        if (lastTake != Long.MIN_VALUE && t < lastTake) {
            t = lastTake;
        }
        for (int k = 0; k < size; k++) {
            int i = (head + k) % CAP;
            double df = frac(t, stamp[i], spread[i]) - given[i];
            if (df > 0) {
                ox += dx[i] * df;
                oy += dy[i] * df;
            }
        }
        ox += restX;
        oy += restY;
        dst[0] = parts ? ox : Math.rint(ox);
        dst[1] = parts ? oy : Math.rint(oy);
        return dst;
    }

    /** Deliver everything still pending right now (used when the camera is not grabbed). */
    public double[] flush() {
        double ox = carryX;
        double oy = carryY;
        carryX = 0;
        carryY = 0;
        for (int k = 0; k < size; k++) {
            int i = (head + k) % CAP;
            ox += dx[i] * (1.0 - given[i]);
            oy += dy[i] * (1.0 - given[i]);
        }
        size = 0;
        out[0] = ox + restX;
        out[1] = oy + restY;
        restX = 0;
        restY = 0;
        return out;
    }

    public void clear() {
        size = 0;
        carryX = 0;
        carryY = 0;
        restX = 0;
        restY = 0;
        lastTake = Long.MIN_VALUE;
    }

    private static double frac(long t, long s, double spreadNs) {
        if (t < s) {
            return 0;
        }
        if (spreadNs <= 0) {
            return 1;
        }
        double f = (t - s) / spreadNs;
        return f >= 1 ? 1 : f;
    }

    public double reportIntervalNs() {
        return reportInterval;
    }

    public boolean spreading() {
        return spreading;
    }

    public int pending() {
        return size;
    }
}
