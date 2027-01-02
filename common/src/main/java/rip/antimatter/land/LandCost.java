package rip.antimatter.land;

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
    /** Land that takes more than this part of a frame is easy to measure, and drawing it twice can be felt: then a few frames have to do, and seldom. */
    private static final double DEAR = .12;
    private static final int FEW_IN_A_ROW = 9, FEW = 6;
    private static final long LONG_REST = 6_000_000_000L;
    private final long[] once = new long[ROWS / 2 * (ROW - SKIPPED)], twice = new long[once.length];
    private int onces, twices;
    private int row = -1, at;
    private long next;
    private double cost, mean;
    private boolean dear;
    /** So many frames after the last one of a measurement the graphics card still works on it. */
    private int after;

    /** Frames are longer now because the land is drawn twice in some of them. */
    public boolean measuring() {
        return row >= 0 || after > 0;
    }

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
            if (after > 0) after--;
            else if (frame > 0) mean += (frame - mean) / (mean == 0 ? 1 : 32);
            if (next == 0) next = now + REST / 10;
            if (now < next) return false;
            row = at = onces = twices = 0;
            dear = cost > DEAR * mean;
            return false;
        }
        if (frame <= 0) {
            stop(now);
            return false;
        }
        int frames = dear ? FEW_IN_A_ROW : ROW;
        if (++at > SKIPPED) {
            if ((row & 1) == 0) once[onces++] = frame;
            else twice[twices++] = frame;
        }
        if (at < frames) return false;
        at = 0;
        int rows = dear ? FEW : ROWS;
        if (++row < rows) return false;
        cost = Math.max(0, middle(twice, twices) - middle(once, onces));
        stop(now);
        return true;
    }

    /** The land has changed: the next answer is needed soon and not after a long rest. */
    public void soon(long now) {
        if (row < 0) next = Math.min(next, now + REST / 3);
    }

    /** Whether there ever was an answer. */
    public boolean known() {
        return cost > 0;
    }

    private void stop(long now) {
        row = -1;
        after = SKIPPED + 2;
        next = now + (cost > DEAR * mean ? LONG_REST : REST);
    }

    /** One slow frame (a tick, a chunk that arrives) must not decide. */
    private static double middle(long[] v, int n) {
        long[] s = Arrays.copyOf(v, n);
        Arrays.sort(s);
        return (s[(s.length - 1) / 2] + s[s.length / 2]) / 2.;
    }

    /** Nanoseconds a frame, as measured last. */
    public double cost() {
        return cost;
    }
}
