package ee.vance.antimatter.frame;

/** Added to vanilla's DeltaTracker.Timer by a mixin: the same math as vanilla, in nanoseconds and doubles. */
public interface PreciseTimer {
    int antimatter$advance(long sampleNanos, boolean advanceGameTime);

    /** Whether advancing to this instant would run at least one tick (no state change). */
    boolean antimatter$wouldTick(long sampleNanos);
}
