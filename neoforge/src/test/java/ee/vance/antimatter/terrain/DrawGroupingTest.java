package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class DrawGroupingTest {
    @Test
    void skipOnlyListsAlreadyInStableBatchOrder() {
        Terrain.Draws draws = Terrain.Draws.get();
        var batches = new Terrain.Batches();
        Random random = new Random(62741);
        try {
            // Alternate contiguous and interleaved runs, growing the primary and scratch arrays independently.
            for (int n : new int[]{1, 2, 3, 21, 337, 4301, 8207}) {
                for (int shape = 0; shape < 4; shape++) {
                    batches.reset();
                    draws.reset();
                    int[] batch = new int[n];
                    boolean grouped = true;
                    for (int i = 0; i < n; i++) {
                        int b = switch (shape) {
                            case 0 -> i / 23;
                            case 1 -> i % 5;
                            case 2 -> i;
                            default -> random.nextInt(Math.min(47, batches.size + 1));
                        };
                        if (b == batches.size) batches.add(null, null, 0, i);
                        if (i > 0 && b < batch[i - 1]) grouped = false;
                        batch[i] = b;
                        batches.n[b]++;
                        draws.curTex = 7 + i * 19;
                        draws.add(i * 6, (1L << 35) + i * 4L, i * 31);
                        draws.batch(i, b);
                    }
                    long before = draws.countAddr(0);
                    draws.groupBy(batches);
                    assertEquals(grouped, draws.countAddr(0) == before);
                    int[] cursor = batches.start.clone();
                    for (int i = 0; i < n; i++) {
                        int pos = cursor[batch[i]]++;
                        assertEquals(i * 6, draws.count(pos));
                        assertEquals((1L << 35) + i * 4L, draws.offset(pos));
                        assertEquals(i * 31, draws.base(pos));
                        assertEquals(7 + i * 19, draws.tex(pos));
                    }
                    int end = 0;
                    for (int i = 0; i < batches.size; i++) {
                        assertEquals(end, batches.start[i]);
                        end += batches.n[i];
                        assertEquals(end, cursor[i]);
                    }
                    assertEquals(n, end);
                }
            }
        } finally {
            draws.reset();
        }
    }
}
