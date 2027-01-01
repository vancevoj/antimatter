package ee.vance.antimatter.early;

/**
 * The frame limits one can choose. The game ends at 250 and calls the next step, 260, Unlimited. That number keeps its meaning, because the game and other mods compare with it, and what is
 * above it is a limit again: up to 500 in tens, up to 1000 in steps of 25.
 */
public final class FpsCap {
    public static final int UNLIMITED = 260, LEAST = 10, MOST = 1000;
    private static final int LOW = UNLIMITED / 10 - 1, TENS = LOW + (500 - UNLIMITED) / 10, ALL = TENS + (MOST - 500) / 25 + 1;
    /** What the game compares its limit with is changed by this (mixin/settings/FpsCapMixin): the limit of this frame. */
    public static int now = UNLIMITED;

    private FpsCap() {
    }

    /** How many places the slider has. The last one is Unlimited. */
    public static int steps() {
        return ALL;
    }

    /** The limit at a place, from 1. */
    public static int value(int step) {
        if (step >= ALL) return UNLIMITED;
        if (step <= LOW) return Math.max(1, step) * 10;
        return step <= TENS ? UNLIMITED + (step - LOW) * 10 : 500 + (step - TENS) * 25;
    }

    /** The place of a limit, for one in between the place below it. */
    public static int step(int value) {
        if (!limits(value)) return ALL;
        if (value < UNLIMITED) return Math.max(1, Math.min(value / 10, LOW));
        if (value <= 500) return Math.max(LOW, LOW + (value - UNLIMITED) / 10);
        return Math.min(ALL - 1, TENS + (value - 500) / 25);
    }

    /** Whether this number holds the game back at all. */
    public static boolean limits(int value) {
        return value > 0 && value != UNLIMITED;
    }
}
