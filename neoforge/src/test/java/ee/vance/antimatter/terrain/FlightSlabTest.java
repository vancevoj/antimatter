package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class FlightSlabTest {
    @Test
    void fixedFirstFitPreservesOrderAndReportsTheLargestLiveHoleOnMisses() {
        Random random = new Random(17442);
        int[] lengths = new int[128];
        for (int i = 0; i < 4096; i++) {
            int count = random.nextInt(lengths.length);
            int need = 1 + random.nextInt(512);
            int first = -1, largest = 0;
            for (int j = 0; j < count; j++) {
                lengths[j] = 1 + random.nextInt(256);
                if (lengths[j] >= need && first < 0) first = j;
                largest = Math.max(largest, lengths[j]);
            }
            lengths[count] = Integer.MAX_VALUE; // stale capacity beyond the live free list
            assertEquals(first >= 0 ? first : ~largest, Arena.fixedFirstFit(lengths, count, need));
        }
    }

    @Test
    void ordinarySlabsAreWholeQuadsAndOversizedMeshesFit() {
        for (int stride : new int[]{24, 28, 32}) {
            int normal = FlightSlab.units(stride, 4);
            assertEquals(0, normal & 3);
            assertTrue(normal * stride <= 8 << 20);
            assertTrue((normal + 4) * stride > 8 << 20);
            assertEquals(normal, FlightSlab.units(stride, normal));
            assertEquals(normal + 100, FlightSlab.units(stride, normal + 100));
            int cap = Integer.MAX_VALUE / stride;
            assertEquals(cap, FlightSlab.units(stride, cap));
            assertThrows(IllegalArgumentException.class, () -> FlightSlab.units(stride, cap + 1));
        }
    }

    @Test
    void arbitrarySectionMasksKeepDisjointRangesOutsideThePrefix() {
        Random random = new Random(37012);
        for (int run = 0; run < 256; run++) {
            int cap = FlightSlab.units(28, 0);
            var slots = new FlightSlab(cap, Occlusion.PREFIX_QUADS);
            int cursor = 0, past = slots.prefix, written = 0;
            while (cursor < cap) {
                int quads = Math.min((cap - cursor) / 4, 1 + random.nextInt(11000));
                int count = random.nextInt(quads + 1) * 6;
                int start = slots.claim(cursor, 4 * quads, count);
                if (count > 0) {
                    assertTrue(start >= past);
                    assertTrue(start + count <= slots.reserved);
                }
                // The same section can change its mask all the way to drawing every face.
                slots.release(count);
                int full = slots.claim(cursor, 4 * quads, quads * 6);
                assertEquals(past, full);
                written += quads * 6;
                cursor += 4 * quads;
                past = full + quads * 6;
                assertEquals(slots.reserved - slots.prefix - written, slots.unused());
            }
            assertEquals(slots.reserved, past);
            slots.release(written);
            assertEquals(slots.reserved - slots.prefix, slots.unused());
        }
    }

    @Test
    void boundsCheckedEvenOnOddSizedMeshes() {
        var slots = new FlightSlab(101, 7);
        assertEquals(0, slots.claim(100, 1, 0));
        assertEquals(slots.reserved - 6, slots.claim(97, 4, 6));
        assertThrows(IllegalArgumentException.class, () -> slots.claim(98, 4, 6));
        assertThrows(IllegalArgumentException.class, () -> slots.claim(0, 5, 12));
        assertThrows(IllegalArgumentException.class, () -> slots.claim(0, 4, 3));
        assertThrows(IllegalArgumentException.class, () -> slots.claim(Integer.MAX_VALUE - 1, 4, 6));
        assertThrows(IllegalStateException.class, () -> slots.release(12));
    }
}
