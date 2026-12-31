package ee.vance.antimatter.worldgen;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The cell memo answers exactly what the pure per-cell function gives, whatever the walk order and collisions. */
class SkyMemoTest {
    private static int f(int x, int y, int z) {
        long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L;
        return (int) (h ^ h >>> 31) & 0xFFFF;
    }

    @Test
    void sameAnswersAsTheFunction() {
        Random r = new Random(1);
        SkyMemo m = new SkyMemo();
        int hits = 0;
        for (int i = 0; i < 200_000; i++) {
            // a walk that mostly stays near a few cells, with jumps (and far coordinates past 2^20 cells)
            int x = (i % 5000 == 0 ? r.nextInt() >> 4 : 0) + r.nextInt(3);
            int y = (i / 20_000) - 6 + r.nextInt(2);
            int z = r.nextInt(3) - (i % 7 == 0 ? 2_000_000 : 0);
            int got = m.get(x, y, z);
            if (got == Integer.MIN_VALUE) {
                got = f(x, y, z);
                m.put(x, y, z, got);
            } else {
                hits++;
            }
            assertEquals(f(x, y, z), got);
        }
        assertEquals(true, hits > 100_000);
    }
}
