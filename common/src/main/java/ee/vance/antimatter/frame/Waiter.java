package ee.vance.antimatter.frame;

import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

/**
 * Sleeps precisely without burning a core. It measures how late this OS wakes a parked thread and only spins for
 * that last sliver. On Linux that is tens of microseconds; on Windows with a coarse timer it can be a millisecond
 * or more. Measured here, never assumed.
 */
public final class Waiter {
    /** EMA of park oversleep in ns. Starts pessimistic. */
    private static double oversleep = 1_000_000.0;

    private Waiter() {
    }

    /** Sleep until {@code deadline} (System.nanoTime) or until {@code done} returns true. Returns the time it woke. */
    public static long until(long deadline, BooleanSupplier done) {
        long now = System.nanoTime();
        while (now < deadline) {
            if (done != null && done.getAsBoolean()) {
                break;
            }
            long rem = deadline - now;
            long margin = (long) (oversleep * 1.5) + 50_000L;
            if (rem > margin) {
                long ask = Math.min(rem - margin, done != null ? 250_000L : Long.MAX_VALUE);
                long t0 = System.nanoTime();
                LockSupport.parkNanos(ask);
                long t1 = System.nanoTime();
                double over = Math.max(0, (t1 - t0) - ask);
                oversleep += 0.05 * (Math.min(over, 20_000_000.0) - oversleep);
                now = t1;
            } else {
                Thread.onSpinWait();
                now = System.nanoTime();
            }
        }
        return now;
    }

    /** Wait (sleeping, not spinning) until {@code done} is true or {@code timeoutNs} passes. */
    public static boolean poll(BooleanSupplier done, long timeoutNs, long stepNs) {
        long end = System.nanoTime() + timeoutNs;
        while (!done.getAsBoolean()) {
            long now = System.nanoTime();
            if (now >= end) {
                return false;
            }
            if (oversleep < stepNs) {
                LockSupport.parkNanos(stepNs);
            } else {
                Thread.yield();
            }
        }
        return true;
    }

    public static double oversleepNs() {
        return oversleep;
    }
}
