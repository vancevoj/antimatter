package rip.antimatter.frame;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OtherClockTest {
    @Test
    void aloneItGoesOnExactly() {
        var c = new OtherClock();
        assertEquals(1000, c.counted(Double.NaN, 1000));
        for (int i = 0; i < 100; i++) assertEquals(1000.25 + i, c.counted(1000.25 + i, 1000 + i));
        assertFalse(c.belongsToOthers());
    }

    /** As with Singleplayer Jitter Fix: after every tick the timer is set to now, although we have counted 12 ms further. */
    @Test
    void noTimeCountsTwice() {
        var c = new OtherClock();
        double counted = 0, mine = Double.NaN;
        long theirs = 0, start = 0;
        for (int tick = 1; tick <= 200; tick++) {
            double upTo = tick * 50 + 12.5;
            counted += upTo - c.counted(mine, theirs);
            mine = upTo;
            theirs = tick * 50; // somebody sets it back
        }
        assertEquals(200 * 50 + 12.5 - start, counted, 1e-6);
        assertTrue(c.belongsToOthers());
    }

    @Test
    void aLongPauseIsTheirs() {
        assertEquals(5000, new OtherClock().counted(1000.5, 5000));
        assertEquals(500, new OtherClock().counted(1000.5, 500), "set back by more than a tick or two: somebody means it");
    }
}
