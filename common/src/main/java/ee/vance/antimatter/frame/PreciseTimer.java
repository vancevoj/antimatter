package ee.vance.antimatter.frame;

/** The game's tick timer with a finer clock (mixin/msf): the same sums in nanoseconds. Times count as Util.getNanos does. */
public interface PreciseTimer {
    /** Ticks to run now. */
    int antimatter$game(long nanos);

    void antimatter$real(long nanos);

    /** Whether going on to this moment would run at least one tick. Changes nothing. */
    boolean antimatter$wouldTick(long nanos);
}
