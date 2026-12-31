package ee.vance.antimatter.land;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.function.IntToDoubleFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Computers of different kinds, played through in a moment. */
class LandNearTest {
    private long time = 1;
    private int asked, largestStep, fewest = 99;
    /** What the server says. */
    private int least = LandNear.LEAST;

    /** Plays so many seconds. {@code ms}: how long a frame takes with so many chunks. Every {@code late}th frame takes 60 ms longer when there are more than 16, 0: none. */
    private int play(LandNear n, int seconds, int own, IntToDoubleFunction ms, int late) {
        int at = n.chunks(own, least);
        long end = time + seconds * 1_000_000_000L;
        for (int i = 0; time < end; i++) {
            long frame = (long) ((ms.applyAsDouble(at) + (late > 0 && at > 16 && i % late == 0 ? 60 : 0)) * 1e6);
            time += frame;
            if (n.frame(time, frame, 1_000_000_000L / 60, own, least, false)) {
                asked++;
                largestStep = Math.max(largestStep, Math.abs(at - n.chunks(own, least)));
                at = n.chunks(own, least);
                fewest = Math.min(fewest, at);
            }
        }
        return at;
    }

    @Test
    void aFastComputerKeepsEverything() {
        LandNear n = new LandNear(0);
        assertEquals(24, play(n, 1800, 24, c -> 5, 0));
        assertEquals(1, asked);
        assertEquals(0, n.learned());
    }

    @Test
    void aSlowOneGetsFewerRingByRing(@TempDir Path folder) {
        LandNear n = new LandNear(0);
        assertEquals(12, play(n, 240, 24, c -> 10 + c * .8, 0));
        assertEquals(13, asked, "once at the beginning, then every ring");
        assertEquals(1, largestStep);
        assertEquals(LandNear.LEAST, fewest);
        // The next session begins there at once.
        n.write(folder);
        LandNear next = new LandNear(LandNear.read(folder));
        assertEquals(12, next.chunks(24, 12));
        assertEquals(8, next.chunks(8, 12), "never more than the player wants");
    }

    @Test
    void stutterCountsToo() {
        assertEquals(16, play(new LandNear(0), 120, 24, c -> 8, 150), "one step helps");
    }

    @Test
    void whatDoesNotHelpIsTakenBack() {
        LandNear n = new LandNear(0);
        assertEquals(24, play(n, 600, 24, c -> 40, 0));
        assertTrue(asked > 1);
        assertEquals(0, n.learned());
        int before = asked;
        play(n, 1200, 24, c -> 40, 0);
        assertEquals(before, asked, "and not tried again");
    }

    @Test
    void afterTenGoodMinutesMoreIsTriedOnce() {
        LandNear n = new LandNear(12);
        assertEquals(16, play(n, 900, 24, c -> 5, 0));
        assertEquals(16, play(n, 1800, 24, c -> 5, 0));
    }

    @Test
    void arrivingSaysNothing() {
        LandNear n = new LandNear(0);
        play(n, 40, 24, c -> 50, 5);
        assertEquals(24, play(n, 600, 24, c -> 6, 0));
        assertEquals(1, asked);
    }

    @Test
    void nobodyLosesSightOfAnotherPlayer() {
        LandNear n = new LandNear(0);
        assertEquals(12, play(n, 240, 24, c -> 10 + c * .8, 0));
        // Somebody comes into sight 17 chunks away: at once, not ring by ring.
        least = 20;
        assertEquals(20, n.chunks(24, least));
        time += 1_000_000;
        assertTrue(n.frame(time, 5_000_000, 16_000_000, 24, least, false), "the server is asked in the same frame");
        assertEquals(20, play(n, 300, 24, c -> 10 + c * .8, 0), "and it stays so");
        // Gone again: back ring by ring, and what was learned still counts.
        least = 12;
        largestStep = 0;
        assertEquals(12, play(n, 60, 24, c -> 10 + c * .8, 0));
        assertEquals(1, largestStep);
        assertEquals(12, n.learned());
    }

    @Test
    void aServerThatSaysNothingIsAskedForEverything() {
        least = 0;
        assertEquals(24, play(new LandNear(12), 600, 24, c -> 50, 5));
        assertEquals(24, new LandNear(12).chunks(24, 0));
    }

    @Test
    void whoeverHasFewIsLeftAlone() {
        for (int own : new int[]{2, 10, 12}) assertEquals(own, play(new LandNear(0), 300, own, c -> 50, 20));
        assertEquals(3, asked, "once for each of them");
    }
}
