package ee.vance.antimatter.frame;

/**
 * When the next frame may begin with VSync on, so that frames begin as evenly as the screen shows them.
 *
 * <p>With VSync the swap waits for the screen, and with OpenGL it often comes back unevenly: at once, then only after
 * two pictures, and so on. The screen still gets a picture every time, but the frames begin in pairs, and so what
 * moves in them was looked at in pairs too. Here the wait is taken out of the swap: the frame waits before it begins,
 * and the swap finds a free place.
 *
 * <p>The screen stays the clock. Nothing trusts the rate the system names (a whole number, 239 or 240 for 239.76):
 * whenever a swap did wait, its end is a beat of the screen. The rate that all of them fall into step with is the true
 * one, and from beats far apart it is known better and better. Frames then begin a little after a beat, at a rate slightly above the screen's, so that a swap has to wait
 * again now and then and gives the next beat. That way the queue to the screen stays full and no picture is shown twice.
 *
 * <p>It only starts where swaps really wait, at the named rate, and come back unevenly. When the beats stop fitting
 * (a variable refresh rate, frames that take too long, another screen), everything is as without it. Pure logic, no
 * clock and no game in here.
 */
final class SwapLock {
    private enum State {LOOKING, FILLING, LOCKED, RESTING, OFF}

    /** Longest unsteadiness of a beat, in nanoseconds: half a millisecond. So good is a measured rate, divided by the time it was measured over. */
    private static final double JITTER = 500_000;
    /** A rate may be known this well or badly, as a share. Frames are faster than the screen by as much, so that they surely are. */
    private static final double BEST = 2e-5, WORST = .004;
    /**
     * So long after a beat a frame begins: safely behind it, and the rest of the refresh is the reserve for a longer frame. A longer
     * reserve would mean to begin before the beat. Then swaps wait again, and the pairs are back.
     */
    private static final double AFTER = JITTER;
    /** The system names a whole number. The true rate is no further from it than this. */
    private static final double NAMED = 1.1;

    private State state = State.LOOKING;
    private double given;
    /** The ends of the last swaps, and of those that waited. */
    private long[] waits = new long[0];
    private int count, waiting, odd, calm, sinceHeavy;
    private double waited;
    private long last;
    private double period, unsure, slot;
    /** A beat long ago: the longer, the better the rate is known. */
    private double first;
    private int misfits, sinceBeat, filling, frames, bad, strikes;
    private double unevenBefore;
    private long restUntil;

    /** Another monitor, window or setting: from the beginning. */
    void reset() {
        look();
        given = 0;
        strikes = 0;
        last = 0;
    }

    boolean locked() {
        return state == State.LOCKED || state == State.FILLING;
    }

    /** It has tried and it does not work here: whoever asked for a limit gets the usual one. */
    boolean off() {
        return state == State.OFF || state == State.RESTING;
    }

    /** One refresh of the screen as measured, in nanoseconds. */
    long period() {
        return (long) period;
    }

    /**
     * After a swap.
     *
     * @param before when it began, {@code after}: when it came back, both in nanoseconds
     * @param hz     the rate the system names
     * @return when the next frame may begin, or 0: at once
     */
    long next(long before, long after, double hz) {
        if (hz != given) {
            reset();
            given = hz;
        }
        double wait = after - before;
        long gap = last == 0 ? 0 : after - last;
        last = after;
        if (state == State.OFF) return 0;
        if (state == State.RESTING) {
            if (after < restUntil) return 0;
            look();
        }
        if (state == State.LOOKING) {
            look(after, wait, gap);
            return 0;
        }
        boolean beat = wait > least() && fits(after);
        if (state == State.LOOKING) return 0;
        frames++;
        if (gap > 1.5 * period) bad++;
        if (frames >= 4 * waits.length) {   // is it better than without?
            if (bad > frames * Math.max(.01, unevenBefore / 3)) {
                rest(after);
                return 0;
            }
            frames = bad = 0;
            strikes = Math.max(0, strikes - 1);
        }
        if (state == State.FILLING) {
            if (!beat) {
                if (++filling > 16) rest(after); // nothing makes a swap wait any more
                return 0;
            }
            state = State.LOCKED;
        }
        if (beat) {
            sinceBeat = 0;
            // At every beat of the wait a place became free and one was taken: after a wait over two of them the next
            // frame has its place now, else at the next beat.
            slot = after + AFTER - (wait > 1.02 * period ? period : 0);
        } else if (++sinceBeat * unsure > 1) {   // long overdue: look for it
            fill();
            return 0;
        }
        double next = slot + period * (1 - unsure);
        if (after - next > .9 * period) {   // a picture was missed: fill the queue again
            fill();
            return 0;
        }
        slot = next;
        return next <= after ? 0 : (long) next;
    }

    /** From here on a swap has waited for the screen. */
    private double least() {
        return Math.max(JITTER, .06e9 / given);
    }

    private void fill() {
        state = State.FILLING;
        filling = sinceBeat = 0;
    }

    private void look() {
        state = State.LOOKING;
        count = 0;
    }

    /** As it is without all this: for a second or two only the clock runs along. */
    private void look(long after, double wait, long gap) {
        int need = (int) ee.vance.antimatter.plain.Old.clamp(given, 120, 360);
        if (waits.length != need) waits = new long[need];
        double named = 1e9 / given;
        if (count == 0) {
            waiting = odd = calm = 0;
            waited = 0;
        } else {
            waited += wait;
            // Uneven of itself, not because a frame had much to do or the ones after it made up for that.
            sinceHeavy = gap - wait > .8 * named ? 0 : sinceHeavy + 1;
            if (sinceHeavy > 4) {
                calm++;
                if (Math.abs(gap - named) > .4 * named) odd++;
            }
        }
        if (wait > least()) waits[waiting++] = after;
        if (++count < need) return;
        count = 0;
        if (waiting < need / 4 || calm < need / 3 || odd < .02 * calm || waited < .15 * (after - waits[0])) return;
        double span = waits[waiting - 1] - waits[0], best = 0, rate = 0, step = Math.min(.1, .1e9 / span);
        for (double f = given - NAMED; f <= given + NAMED; f += step) {
            double in = step(f);
            if (in > best) {
                best = in;
                rate = f;
            }
        }
        for (double f = rate - step; f <= rate + step; f += step / 10) {
            double in = step(f);
            if (in > best) {
                best = in;
                rate = f;
            }
        }
        if (best < .75 || span < .5e9) return; // they are no beats of a screen
        period = 1e9 / rate;
        unsure = ee.vance.antimatter.plain.Old.clamp(1.5 * JITTER / span, BEST, WORST);
        first = waits[0];
        unevenBefore = (double) odd / calm;
        frames = bad = misfits = 0;
        fill();
    }

    /** How well all waits end in step with this rate: 1 is always at the same moment of a refresh, 0 at any. */
    private double step(double rate) {
        double c = 0, s = 0;
        for (int i = 0; i < waiting; i++) {
            double at = 2 * Math.PI * ((waits[i] - waits[0]) / 1e9 * rate % 1);
            c += Math.cos(at);
            s += Math.sin(at);
        }
        return Math.sqrt(c * c + s * s) / waiting;
    }

    /** Whether the end of this wait is a beat of the screen. If so, the rate is known a little better now. */
    private boolean fits(long after) {
        double so = after - first, passed = Math.rint(so / period), off = Math.abs(so - passed * period);
        if (passed < 1) return true;
        if (off > Math.min(.35 * period, so * unsure + 1.5 * JITTER)) {   // it waited for something else, or the screen has another rate now
            if (++misfits < 6) return false;
            look();
            if (++strikes > 12) state = State.OFF;
            return false;
        }
        misfits = 0;
        double better = 1.5 * JITTER / so;
        if (better < unsure || unsure == BEST) {
            period = so / passed;
            unsure = Math.max(BEST, better);
        }
        return true;
    }

    private void rest(long after) {
        look();
        state = ++strikes > 6 ? State.OFF : State.RESTING;
        restUntil = after + (1_000_000_000L << Math.min(6, strikes));
    }
}
