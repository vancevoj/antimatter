package rip.antimatter.frame;

/**
 * Minecraft's timer keeps the whole millisecond it has counted up to, and nobody but the timer itself sets it. Ours counts in parts of one and may be ahead in a frame with a
 * tick. A mod that sets the millisecond back to now lets that part count twice: the game then ticks a little too fast, and a server sets its player back for it.
 */
public final class OtherClock {
    private static final int ENOUGH = 5;
    private static final double AHEAD = 100;
    private int times;

    /** Up to where time is counted already. {@code mine}: what we know exactly, {@code theirs}: what stands in the timer, both in milliseconds. */
    public double counted(double mine, long theirs) {
        if (Double.isNaN(mine) || Math.floor(mine) == theirs) return Double.isNaN(mine) ? theirs : mine;
        times++;
        return theirs < mine && mine - theirs < AHEAD ? mine : theirs;
    }

    /** Somebody else sets the timer again and again: it is better off without us. */
    public boolean belongsToOthers() {
        return times >= ENOUGH;
    }
}
