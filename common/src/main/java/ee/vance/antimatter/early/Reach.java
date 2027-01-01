package ee.vance.antimatter.early;

import java.util.Arrays;

/**
 * Keeps a computer at the refresh rate of its monitor with the best picture that leaves a reserve. It is told once a second how long the processor and
 * the graphics card worked on a frame, not how far apart the frames were: with VSync those are always equally far apart, however much
 * room there is.
 *
 * <p>Too much work is answered within two seconds, by the setting that hides the change best. More is tried as soon as the last seconds all
 * had room for it, and the more room there is, the more goes up at once. A step that turned out too dear is not taken again for a while, each time longer.
 */
public final class Reach {
    /** Shares of the time a frame has: filled up to here, too much from here on, far too much. The rest is what keeps the slowest frames in time. */
    public static final double FULL = .78, HIGH = .92, FAR = 1.12;
    /** Seconds: calm before a step up, rest after any change, and how long a step stays forbidden at first and at most. */
    static final int CALM = 3, REST = 2, FIRST = 30, LONGEST = 3600;
    /** With less than this share of the time in use, everything there is room for goes up at once, not one step after the other. */
    static final double AMPLE = .6;
    private static final int MEMORY = 20;

    private final Ladder ladder;
    private final int[] at, wanted;
    private final long[][] until;
    private final int[][] times;
    /** The work of the last seconds at the lowest steps, so that it means the same after a change: processor, graphics card. */
    private final double[][] base = new double[MEMORY][];
    /** A setting that is {@link Ladder.Knob#slow} goes up at most once in so many seconds, and not within ten minutes after it was too much. */
    static final int SLOW = 180, SLOW_FIRST = 600;
    private final int[] moved;
    private int seconds, high, rest, quiet;
    private boolean stuck, urgent;
    /** So many seconds in a row nothing smooth is left and the rate is missed; then one step down of what a late frame is paid for, at most once in so many seconds. */
    static final int MISSED = 5, URGENT = 60;
    private int missed, lastUrgent = -URGENT;

    /** @param at the steps in use, by the settings of the ladder */
    public Reach(Ladder ladder, int[] at) {
        this.ladder = ladder;
        this.at = at.clone();
        wanted = at.clone();
        until = new long[at.length][];
        times = new int[at.length][];
        moved = new int[at.length];
        Arrays.fill(moved, -SLOW);
        for (int i = 0; i < at.length; i++) {
            until[i] = new long[ladder.knobs.get(i).values().length];
            times[i] = new int[until[i].length];
        }
    }

    /**
     * How long the processor worked on a frame, in milliseconds, with a third more for its slower frames.
     *
     * @param busy   how long the busiest thread of a frame really ran, on the mean
     * @param toSwap what nine of ten frames took from their beginning to the swap, or 0 where that says nothing. It may hold a wait: with VSync the
     *               driver of the graphics card can stop the game in the middle of a frame until the screen is ready
     */
    public static double processor(double busy, double toSwap) {
        return toSwap > 0 ? Math.min(1.3 * busy, toSwap) : 1.3 * busy;
    }

    public int[] at() {
        return at.clone();
    }

    /** Frames take too long and nothing is left that may go down while somebody plays: Distant Land has to give way. */
    public boolean stuck() {
        return stuck;
    }

    public boolean settled() {
        return quiet >= 30;
    }

    /** The share of a frame's time that is worked, at the hardest second of the last twenty, at the steps in use. 0: not known yet. */
    public double load(double time) {
        double most = 0;
        for (double[] b : base) if (b != null) most = Math.max(most, Math.max(b[0] * ladder.work(at, 0), b[1] * ladder.work(at, 1)));
        return most / time;
    }

    /**
     * One second of play.
     *
     * @param cpu  and {@code gpu}: how long they worked on a frame, in milliseconds; not the mean but what nine of ten frames stay under
     * @param time how long a frame may take at this refresh rate
     * @param room how much of the time belongs to somebody else (Distant Land), as a share
     * @param hold somebody else is just changing: nothing goes up now
     * @return true when steps have changed: {@link #at}
     */
    public boolean second(double cpu, double gpu, double time, double room, boolean hold) {
        seconds++;
        quiet++;
        urgent = false;
        if (rest > 0) {   // the change before is not in the numbers yet
            rest--;
            return false;
        }
        base[seconds % MEMORY] = new double[]{cpu / ladder.work(at, 0), gpu / ladder.work(at, 1)};
        double load = Math.max(cpu, gpu) / time;
        high = load > HIGH ? high + 1 : 0;
        if (load <= HIGH) {
            stuck = false;
            missed = 0;
        }
        if (load > FAR || high >= 2) {
            boolean changed = down(cpu, gpu, time);
            stuck = !changed;
            if (changed || hold) missed = 0;
            else if (++missed >= MISSED && seconds - lastUrgent >= URGENT) return urgent(cpu, gpu);
            return changed;
        }
        if (hold || quiet < CALM || load(time) > FULL - room) return false;
        boolean changed = up(time, FULL - room), more = changed && load(time) < AMPLE;
        while (more) more = up(time, AMPLE) && load(time) < AMPLE;
        if (changed) changed();
        return changed;
    }

    /** The last change was one of the programs of a pack, down, in the middle of playing. */
    public boolean urgent() {
        return urgent;
    }

    /** Every frame is late and nothing else can go down: one late frame for the change is better than all of them. Never up. */
    private boolean urgent(double cpu, double gpu) {
        double c0 = cpu / ladder.work(at, 0), g0 = gpu / ladder.work(at, 1), now = Math.max(cpu, gpu), least = Double.MAX_VALUE;
        int best = -1;
        for (int i = 0; i < at.length; i++) {
            Ladder.Knob k = ladder.knobs.get(i);
            if (at[i] == 0 || !k.slow()) continue;
            at[i]--;
            double saved = now - Math.max(c0 * ladder.work(at, 0), g0 * ladder.work(at, 1));
            at[i]++;
            if (saved <= now * .003) continue;
            double loss = (k.sight()[at[i]] - k.sight()[at[i] - 1]) / saved;
            if (loss < least) {
                least = loss;
                best = i;
            }
        }
        if (best < 0) return false;
        until[best][at[best]] = seconds + SLOW_FIRST;
        because(best, at[best], c0, g0);
        at[best]--;
        moved[best] = lastUrgent = seconds;
        missed = 0;
        urgent = true;
        changed();
        return true;
    }

    private boolean down(double cpu, double gpu, double time) {
        high = 0;
        boolean changed = false;
        double c0 = cpu / ladder.work(at, 0), g0 = gpu / ladder.work(at, 1);
        while (true) {
            double now = Math.max(c0 * ladder.work(at, 0), g0 * ladder.work(at, 1));
            if (now <= FULL * time) break;
            int best = -1;
            double least = Double.MAX_VALUE;
            for (int i = 0; i < at.length; i++) {
                Ladder.Knob k = ladder.knobs.get(i);
                if (at[i] == 0 || !k.live()) continue;
                at[i]--;
                double saved = now - Math.max(c0 * ladder.work(at, 0), g0 * ladder.work(at, 1));
                at[i]++;
                if (saved <= now * .003) continue; // the other side is the slow one
                double loss = (k.sight()[at[i]] - k.sight()[at[i] - 1]) / saved;
                if (loss < least) {
                    least = loss;
                    best = i;
                }
            }
            if (best < 0) break;
            // This value was too much: not again soon.
            int n = Math.min(6, times[best][at[best]]++);
            until[best][at[best]] = seconds + Math.min(LONGEST, (long) (ladder.knobs.get(best).slow() ? SLOW_FIRST : FIRST) << n);
            because(best, at[best], c0, g0);
            at[best]--;
            moved[best] = seconds;
            changed = true;
        }
        if (changed) changed();
        return changed;
    }

    private boolean up(double time, double share) {
        int best = -1;
        double most = 0, now = load(time);
        for (int i = 0; i < at.length; i++) {
            Ladder.Knob k = ladder.knobs.get(i);
            if (at[i] + 1 >= k.values().length || !k.live() || seconds < until[i][at[i] + 1] || k.slow() && seconds - moved[i] < SLOW) continue;
            at[i]++;
            double then = load(time);
            at[i]--;
            if (then > share) continue;
            double worth = (k.sight()[at[i] + 1] - k.sight()[at[i]]) / (Math.max(0, then - now) + .002);
            if (worth > most) {
                most = worth;
                best = i;
            }
        }
        if (best < 0) return false;
        at[best]++;
        moved[best] = seconds;
        return true;
    }

    private void changed() {
        rest = REST;
        quiet = 0;
    }

    /**
     * A menu is open, or a world is about to be joined: now everything may change. The whole picture is planned again from what frames have really
     * cost. Small gains are not worth it: only when there is much room or too little.
     */
    public boolean menu(double time, double room) {
        if (load(time) == 0 || seconds < 15) return false;
        // One hard second, a flight into new land for example, does not decide: what counts is the load that comes again and again.
        double[] often = often();
        double now = Math.max(often[0] * ladder.work(at, 0), often[1] * ladder.work(at, 1)) / time;
        int[] then = ladder.plan(often, (FULL - room) * time, null, null);
        boolean needed = now > HIGH || gaveWay();
        if (!needed && sight(then) < sight(at) + .02) return false;
        // What was too much a moment ago stays down, unless something else makes room for it now.
        if (!needed) for (int i = 0; i < then.length; i++) while (then[i] > at[i] && blocked(i, then[i], often)) then[i]--;
        for (int i = 0; i < then.length; i++) {
            if (!ladder.knobs.get(i).slow()) continue;
            if (then[i] > at[i] && (seconds - moved[i] < SLOW || blocked(i, at[i] + 1, often))) then[i] = at[i];
            if (then[i] < at[i]) {
                until[i][at[i]] = seconds + SLOW_FIRST;
                because(i, at[i], often[0], often[1]);
            }
            if (then[i] != at[i]) moved[i] = seconds;
        }
        if (Arrays.equals(then, at)) return false;
        System.arraycopy(then, 0, at, 0, at.length);
        changed();
        return true;
    }

    /** What a frame cost at the lowest steps when a value was found too much, by setting and step, and which side it was: +processor, -graphics card. */
    private final java.util.Map<Integer, Double> why = new java.util.HashMap<>();
    /** So much cheaper than then, and it was something that is over: another program, a storm of chunks. */
    private static final double GONE = .75;

    private void because(int knob, int step, double cpu, double gpu) {
        why.put(knob * 64 + step, cpu * ladder.work(at, 0) >= gpu * ladder.work(at, 1) ? cpu : -gpu);
    }

    /** This value was too much a moment ago, and what made it so is still there. */
    private boolean blocked(int knob, int step, double[] often) {
        if (seconds >= until[knob][step]) return false;
        Double then = why.get(knob * 64 + step);
        return then == null || (then > 0 ? often[0] > GONE * then : often[1] > -GONE * then);
    }

    /** What a frame costs at the lowest steps, processor and graphics card, in the third hardest of the last twenty seconds. */
    private double[] often() {
        double[] out = new double[2];
        for (int side = 0; side < 2; side++) {
            int k = side;
            double[] v = Arrays.stream(base).filter(java.util.Objects::nonNull).mapToDouble(b -> b[k]).sorted().toArray();
            if (v.length > 0) out[side] = v[Math.max(0, v.length - 3)];
        }
        return out;
    }

    private double sight(int[] steps) {
        double s = 0;
        for (int i = 0; i < steps.length; i++) s += ladder.knobs.get(i).sight()[steps[i]];
        return s;
    }

    /** A setting that may change while somebody plays had to go down a moment ago, perhaps because the render distance is too long: they change places in the menu. */
    private boolean gaveWay() {
        for (int i = 0; i < at.length; i++) if (at[i] + 1 < until[i].length && seconds < until[i][at[i] + 1]) return true;
        return false;
    }
}
