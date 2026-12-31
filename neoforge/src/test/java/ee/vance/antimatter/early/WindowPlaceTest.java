package ee.vance.antimatter.early;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which monitor a window goes full screen on, and where it goes when it leaves it. */
class WindowPlaceTest {
    private static final int[] LEFT = {0, 0, 2560, 1440}, RIGHT = {2560, 180, 1920, 1080};
    private static final int[][] BOTH = {LEFT, RIGHT};

    private static int[] r(int... n) {
        return n;
    }

    @Test
    void theMonitorWithMostOfTheWindow() {
        assertEquals(0, WindowPlace.monitor(r(853, 480, 854, 480), BOTH));
        assertEquals(1, WindowPlace.monitor(r(3000, 400, 854, 480), BOTH));
        assertEquals(1, WindowPlace.monitor(r(2400, 400, 854, 480), BOTH), "more of it on the right one");
        assertEquals(0, WindowPlace.monitor(r(-5000, 0, 854, 480), BOTH), "none: the first");
        assertEquals(-1, WindowPlace.monitor(r(0, 0, 854, 480), new int[0][]));
    }

    @Test
    void backToTheSizeAndPlaceItHad() {
        assertArrayEquals(r(100, 90, 1280, 720), WindowPlace.leaving(r(100, 90, 1280, 720), LEFT));
        assertArrayEquals(r(2600, 200, 1280, 720), WindowPlace.leaving(r(2600, 200, 1280, 720), RIGHT));
        assertArrayEquals(r(0, 27, 2560, 1386), WindowPlace.leaving(r(0, 27, 2560, 1386), LEFT), "maximized above a panel");
    }

    /** Full screen on another monitor than the window came from: the size it had, in the middle of this one. */
    @Test
    void inTheMiddleOfAnotherMonitor() {
        assertArrayEquals(r(2560 + 320, 180 + 180, 1280, 720), WindowPlace.leaving(r(100, 90, 1280, 720), RIGHT));
    }

    @Test
    void aSensibleSizeWhenThereIsNone() {
        int[] want = r(427, 240, 1706, 960);
        assertArrayEquals(want, WindowPlace.leaving(null, LEFT));
        assertArrayEquals(want, WindowPlace.leaving(r(0, 0, 0, 0), LEFT));
        assertArrayEquals(want, WindowPlace.leaving(r(0, 0, 2560, 1440), LEFT), "as large as the monitor: it would look as if nothing had happened");
        assertArrayEquals(r(0, 0, 320, 240), WindowPlace.leaving(null, r(0, 0, 320, 240)));
    }
}
