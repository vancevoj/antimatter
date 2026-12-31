package ee.vance.antimatter.memory;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MemoryFullTest {
    private static final long GB = 1L << 30, MB = 1L << 20, SECOND = 1_000_000_000L;

    /** As measured with ATM10 and 6 GB: 6065 of 6144 MB after every cleanup, one every 0.7 seconds. */
    @Test
    void aFullMemoryIsSaid() {
        MemoryFull m = new MemoryFull();
        int said = -1;
        for (int i = 0; i < 20 && said < 0; i++) if (m.pause(-7 * SECOND + i * 7 * SECOND / 10, 600, 6065 * MB, 6144 * MB)) said = i;
        assertEquals(3, said, "after two seconds, not after the first cleanup");
    }

    @Test
    void ordinaryCleanupsAreNot() {
        MemoryFull m = new MemoryFull();
        for (int i = 0; i < 200; i++) {
            assertFalse(m.pause(i * SECOND / 2, 20, 6000 * MB, 6144 * MB), "short");
            assertFalse(m.pause(i * SECOND / 2, 700, 4000 * MB, 6144 * MB), "much is free after it");
            if (i % 15 == 0) assertFalse(m.pause(i * SECOND, 700, 6100 * MB, 6144 * MB), "now and then");
        }
    }

    @Test
    void theAdviceFitsTheComputer() {
        assertEquals(8, MemoryFull.better(6 * GB, 32 * GB));
        assertEquals(6, MemoryFull.better(2 * GB, 16 * GB));
        assertEquals(11, MemoryFull.better(8 * GB, 32 * GB));
        assertEquals(5, MemoryFull.better(4 * GB, 8 * GB));
        assertEquals(0, MemoryFull.better(6 * GB, 8 * GB), "no room for more");
    }
}
