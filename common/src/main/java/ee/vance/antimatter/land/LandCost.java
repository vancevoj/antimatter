package ee.vance.antimatter.land;

import java.util.Arrays;

/**
 * Finds out what drawing the land really costs in a frame. Clocks of graphics drivers cannot be trusted with that (one said a
 * fiftieth of the truth), so the land is drawn twice for a few frames now and then, which nobody can see, and those frames are
 * compared with the ones between them. What counts is how long frames take: where the processor is the slower one, or a limit holds the
 * frames back, more land costs nothing, and that is the right answer.
 */
public final class LandCost {
    /** Frames of one kind in a row. The first few still show the kind before: the graphics card is some frames behind. */
    static final int ROW = 12, SKIPPED = 4, ROWS = 12;
    private static final long REST = 3_000_000_000L;
    private final double[] once = new double[ROWS / 2], twice = new double[ROWS / 2];
    private int row = -1, at;
    private long sum, next;
    private double cost;

    /** Whether the land is to be drawn twice in the frame that begins. */
    public boolean twice() {
        return row >= 0 && (row & 1) != 0;
    }

    /**
     * A frame is over.
     *
     * @param frame how long it took, 0 when it says nothing (a pause)
     * @return true when there is a new answer
     */
    public boolean frame(long now, long frame) {
        if (row < 0) {
            if (next == 0) next = now + REST / 3;
            if (now < next) return false;
            row = at = 0;
            sum = 0;
            return false;
        }
        if (frame <= 0) {
            stop(now);
            return false;
        }
        if (++at > SKIPPED) sum += frame;
        if (at < ROW) return false;
        ((row & 1) == 0 ? once : twice)[row / 2] = (double) sum / (ROW - SKIPPED);
        at = 0;
        sum = 0;
        if (++row < ROWS) return false;
        cost = Math.max(0, middle(twice) - middle(once));
        stop(now);
        return true;
    }

    private void stop(long now) {
        row = -1;
        next = now + REST;
    }

    /** One slow frame (a tick, a chunk that arrives) must not decide. */
    private static double middle(double[] v) {
        double[] s = v.clone();
        Arrays.sort(s);
        return (s[(s.length - 1) / 2] + s[s.length / 2]) / 2;
    }

    /** Nanoseconds a frame, as measured last. */
    public double cost() {
        return cost;
    }
}
