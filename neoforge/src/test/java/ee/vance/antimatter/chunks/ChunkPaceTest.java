package ee.vance.antimatter.chunks;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkPaceTest {
    private static final long MS = 1_000_000L;

    /** Whatever the frame rate, what came together is through in 20 ms and no frame takes more than its share. */
    @Test
    void throughInTime() {
        for (long frame : new long[]{MS / 5, MS / 2, MS, 3 * MS, 6 * MS, 9 * MS}) {
            for (int came = 2; came <= 64; came++) {
                int waiting = came, most = 0;
                long at = 0;
                while (waiting > 0) {
                    int n = Math.min(waiting, ChunkPace.share(waiting, 20 * MS - at, frame));
                    assertTrue(n > 0);
                    most = Math.max(most, n);
                    waiting -= n;
                    at += frame;
                }
                assertTrue(at <= 20 * MS + frame, came + " chunks at " + frame + " ns took " + at);
                long frames = 20 * MS / frame;
                assertTrue(most <= came / frames + 2, came + " chunks at " + frame + " ns: " + most + " in one frame");
            }
        }
    }

    @Test
    void slowComputersAsBefore() {
        assertEquals(Integer.MAX_VALUE, ChunkPace.share(9, 20 * MS, 11 * MS));
        assertEquals(Integer.MAX_VALUE, ChunkPace.share(9, 20 * MS, 0));
        assertEquals(Integer.MAX_VALUE, ChunkPace.share(9, -5 * MS, MS));
    }

    @Test
    void oneLongFrameDoesNotCount() {
        long f = 2 * MS;
        assertTrue(ChunkPace.usual(f, 300 * MS) <= 2 * MS + MS / 4);
        assertEquals(f, ChunkPace.usual(f, -1));
        assertEquals(3 * MS, ChunkPace.usual(0, 3 * MS));
    }
}
