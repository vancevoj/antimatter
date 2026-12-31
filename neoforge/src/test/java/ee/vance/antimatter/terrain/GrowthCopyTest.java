package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class GrowthCopyTest {
    @Test
    void boundedCopiesMatchOneShotGrowthAcrossLiveOverwrites() {
        Random random = new Random(104439);
        for (int run = 0; run < 300; run++) {
            int oldSize = 1 + random.nextInt(8192);
            int size = oldSize + 1 + random.nextInt(6144);
            int slice = 16 + random.nextInt(512);
            byte[][] stores = {new byte[oldSize], new byte[size], new byte[slice]};
            random.nextBytes(stores[0]);
            Arrays.fill(stores[1], (byte) 0x5a);
            int[] copied = new int[1];
            GrowthCopy plan = new GrowthCopy(0, 1, 2, oldSize, size, slice, (from, start, to, offset, bytes) -> {
                assertEquals(1, to);
                assertTrue(bytes > 0);
                assertTrue(from == 0 && start == offset || from == 2 && start == 0 && offset >= oldSize);
                System.arraycopy(stores[from], Math.toIntExact(start), stores[to], Math.toIntExact(offset), Math.toIntExact(bytes));
                copied[0] += Math.toIntExact(bytes);
            });
            int steps = 0;
            do {
                for (int i = 0; i < 3; i++) {
                    int start = random.nextInt(oldSize);
                    int length = random.nextInt(oldSize - start + 1);
                    Arrays.fill(stores[0], start, start + length, (byte) random.nextInt());
                    plan.written(start, length);
                }
                copied[0] = 0;
                boolean complete = plan.step();
                assertEquals(Math.min(slice, size - steps * slice), copied[0]);
                steps++;
                if (complete) break;
            } while (true);
            assertEquals((size + slice - 1) / slice, steps);
            assertArrayEquals(Arrays.copyOf(stores[0], size), stores[1]);
            copied[0] = 0;
            assertTrue(plan.step());
            assertEquals(0, copied[0]);
        }
    }

    @Test
    void noMirrorBeforePrefixAndOnlyTheAlreadyCopiedPartAfterwards() {
        int[] copied = new int[1];
        GrowthCopy plan = new GrowthCopy(5, 6, 7, 100, 140, 64,
                (source, start, target, offset, bytes) -> copied[0] += Math.toIntExact(bytes));
        plan.written(0, 100);
        assertEquals(0, copied[0]);
        assertFalse(plan.step()); // 40 bytes cleared, 24 bytes copied
        copied[0] = 0;
        plan.written(24, 76);
        assertEquals(0, copied[0]);
        plan.written(8, 36);
        assertEquals(16, copied[0]);
        assertThrows(IllegalArgumentException.class, () -> plan.written(99, 2));
        assertThrows(IllegalArgumentException.class, () -> plan.written(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> plan.written(1, Long.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> plan.written(0, -1));
    }

    @Test
    void noSpeculativeExpansionForSmallSparseOrExtremeBuffers() {
        for (int stride : new int[]{28, 32}) {
            for (int mib : new int[]{4, 8, 16, 32, 64, 128, 256, 512, 1024}) {
                int capacity = (mib << 20) / stride;
                assertEquals(0, Arena.expansion(capacity, capacity * 3L / 4, stride));
                int target = Arena.expansion(capacity, capacity * 9L / 10, stride);
                if (mib < 12 || mib > 256) {
                    assertEquals(0, target);
                } else {
                    assertTrue(target > capacity);
                    assertTrue((target - capacity) * (long) stride <= (64L << 20));
                    assertTrue(target <= capacity * 1.5);
                }
            }
        }
    }
}
