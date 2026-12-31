package ee.vance.antimatter.frame;

import java.util.function.LongSupplier;

/**
 * How far another clock is from System.nanoTime(). A reading can only be as exact as it was quick: the other clock was
 * read somewhere between two of our own. The first call into a library takes a millisecond or two, so the first reading is
 * the worst one. The quickest reading counts, until one comes that cannot be true together with it (the computer slept,
 * or the clocks run apart).
 */
final class ClockOffset {
    private final LongSupplier other;
    private long offset, width = -1;

    ClockOffset(LongSupplier other) {
        this.other = other;
    }

    /** System.nanoTime() minus the other clock. */
    long get() {
        long a = System.nanoTime(), o = other.getAsLong(), b = System.nanoTime();
        return note(a, o, b);
    }

    long note(long before, long theirs, long after) {
        long w = after - before, seen = before + w / 2 - theirs;
        if (width < 0 || w <= width || Math.abs(seen - offset) > (w + width) / 2 + 1) {
            offset = seen;
            width = w;
        }
        return offset;
    }

    /** The offset is right to within half of this many nanoseconds. */
    long width() {
        return width;
    }
}
