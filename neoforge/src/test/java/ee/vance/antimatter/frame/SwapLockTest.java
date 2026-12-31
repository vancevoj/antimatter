package ee.vance.antimatter.frame;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Frames against a screen that is calculated: how evenly they begin, and whether a picture is shown twice. */
class SwapLockTest {
    /**
     * What came out: the share of late begins, the share of pictures whose content is not one step after the one before (what one
     * sees: shown twice, or two frames begun in a pair), pictures shown twice, how long a frame is under way, frames a second.
     */
    record Run(double late, double jumps, int twice, double delay, double fps, boolean locked) {
    }

    /**
     * A screen with three buffers. A swap needs a free one. {@code pairs}: how often whoever waits is only told at the
     * second picture that one is free, which gives the rhythm measured with OpenGL (0, 4 and 8 ms at 240 Hz).
     */
    private static Run run(double hz, double named, double pairs, boolean with, double work, double heavy, int seconds) {
        Random r = new Random(7);
        SwapLock lock = new SwapLock();
        double period = 1e9 / hz, now = 1e9, lastBegin = 0, delay = 0;
        ArrayDeque<double[]> queued = new ArrayDeque<>();
        long beat = (long) (now / period) + 1;   // the next picture of the screen
        int free = 2, late = 0, twice = 0, frames = 0, shown = 0, jumps = 0;
        double seen = 0;
        double end = now + seconds * 1e9, counted = now + 9e9, loaded = now + 4e9;
        while (now < end) {
            double begin = now;
            if (begin > counted) {
                frames++;
                if (begin - lastBegin > 1.5 * period) late++;
            }
            lastBegin = begin;
            now += work * (.7 + .6 * r.nextDouble()) + (r.nextInt(400) == 0 ? heavy : 0);
            if (now < loaded) now += r.nextInt(6) == 0 ? 3e7 * r.nextDouble() : 0; // the world is still being built
            double before = now;
            queued.add(new double[]{begin, now});
            free--;
            boolean second = false;
            while (beat * period <= now || free <= 0 || second) {
                double t = beat++ * period;
                boolean waits = t > now;
                // the screen takes the next picture, and the one before it is free again
                var p = queued.peek();
                if (p != null && p[1] <= t) {
                    queued.poll();
                    free++;
                    if (p[0] > counted) {
                        delay += t - p[0];
                        shown++;
                        if (Math.abs(p[0] - seen - period) > .5 * period) jumps++;
                    }
                    seen = p[0];
                } else if (t > counted) {
                    twice++;
                    jumps++;
                }
                if (!waits) continue;
                now = t + 1e5 * r.nextDouble();
                second = !second && r.nextDouble() < pairs;   // asleep until the next one
            }
            long next = with ? lock.next((long) before, (long) now, named) : 0;
            if (next > now) now = next + 2e4 * r.nextDouble();
        }
        return new Run((double) late / frames, (double) jumps / (shown + twice), twice, delay / shown, frames / ((end - counted) / 1e9), lock.locked());
    }

    @Test
    void framesBeginEvenlyOnEveryScreen() {
        double[][] screens = {{239.76, 239}, {239.76, 240}, {240, 240}, {143.98, 143}, {143.98, 144}, {60, 60}, {59.94, 59}, {59.94, 60}, {164.9, 165}, {360, 360}};
        for (double pairs : new double[]{.2, 1}) for (double[] s : screens) {
            Run today = run(s[0], s[1], pairs, false, 400_000, 0, 60), ours = run(s[0], s[1], pairs, true, 400_000, 0, 60);
            String what = s[0] + " named " + s[1] + ", pairs " + pairs + ": today " + today + ", ours " + ours;
            assertTrue(today.late > .1, what);
            assertTrue(ours.locked, what);
            assertTrue(ours.late < .005, what);
            assertTrue(ours.twice <= today.twice + 4, what);
            assertTrue(ours.delay < today.delay, what);
            assertTrue(ours.fps > today.fps * .998, what);
        }
    }

    @Test
    void whatIsEvenAlreadyStaysAsItIs() {
        Run ours = run(239.76, 240, 0, true, 400_000, 0, 30);
        assertFalse(ours.locked, ours.toString());
    }

    /** Now and then a frame takes longer than one picture or three. A shorter queue makes up for less, but far fewer frames are late. */
    @Test
    void aHitchIsMadeUpFor() {
        for (double heavy : new double[]{6e6, 15e6}) {
            Run today = run(239.76, 240, .5, false, 400_000, heavy, 60), ours = run(239.76, 240, .5, true, 400_000, heavy, 60);
            String what = "today " + today + ", ours " + ours;
            assertTrue(ours.late < today.late / 2, what);
            assertTrue(ours.jumps < today.jumps / 4, what);
            assertTrue(ours.fps > today.fps * .995, what);
        }
    }

    /** Too much work for the rate of the screen: nothing is held back. */
    @Test
    void framesThatTakeTooLongAreLeftAlone() {
        for (double work : new double[]{4.4e6, 7e6}) {
            Run today = run(239.76, 240, .5, false, work, 0, 40), ours = run(239.76, 240, .5, true, work, 0, 40);
            assertTrue(ours.fps > today.fps * .995, "today " + today + ", ours " + ours);
        }
    }

    /** A screen that waits for the frames, or a driver that does not wait at all: no beat, no limit. */
    @Test
    void withoutABeatNothingWaits() {
        SwapLock l = new SwapLock();
        Random r = new Random(3);
        long now = 1_000_000_000L;
        for (int i = 0; i < 20_000; i++) {
            now += 5_000_000 + r.nextInt(2_000_000); // 140 to 200 a second on a screen up to 240
            assertEquals(0, l.next(now - 20_000, now, 240));
        }
        for (int i = 0; i < 20_000; i++) {
            now += 900_000;
            assertEquals(0, l.next(now - 20_000, now, 240));
        }
    }

    /** The screen stops being the clock while it is locked: soon everything is as before. */
    @Test
    void itLetsGo() {
        SwapLock l = new SwapLock();
        long now = 1_000_000_000L, t = 4_166_667;
        for (int i = 0; i < 400; i++) {   // the pairs
            long before = now + 300_000;
            now = i % 2 == 0 ? before + 7_700_000 : before + 5_000;
            long next = l.next(before, now, 240);
            if (next > now) now = next;
        }
        int held = 0;
        for (int i = 0; i < 24_000; i++) {   // from here on no swap waits
            now += 300_000;
            long next = l.next(now - 5_000, now, 240);
            if (next > now) {
                held++;
                now = next;
            }
        }
        assertTrue(held < 6_000, held + " frames held");
    }
}
