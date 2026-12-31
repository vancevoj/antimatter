package ee.vance.antimatter.terrain;

import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShadowPartsTest {
    @Test
    void everySplitMatchesTheOriginalScanInOrder() {
        ShadowParts index = new ShadowParts();
        Random rng = new Random(3);
        int n = 13;
        Region[] regions = new Region[n];
        int[] first = new int[n], end = new int[n];
        SectionData[] sections = new SectionData[n * 256];
        for (int j = 0; j < sections.length; j++) sections[j] = new SectionData();
        for (int map = 0; map < 7; map++) {
            int size = 0;
            for (int i = n - 1; i >= 0; i--) {
                regions[i] = new Region(Region.key(rng.nextInt(10000)-5000, rng.nextInt(64)-32, rng.nextInt(10000)-5000));
                first[i] = size;
                for (int slot = 0; slot < 256; slot++) {
                    if (rng.nextInt(7) <= map) sections[size++].slot = slot;
                }
                end[i] = size;
            }
            index.invalidate();
            for (int count = 2; count <= 32; count++) {
                index.prepare(count, regions, n, first, end, sections, size);
                for (int part = 0; part < count; part++) {
                    for (int i = 0; i < n; i++) {
                        Region r = regions[i];
                        int at = index.first(i, part);
                        for (int k = first[i]; k < end[i]; k++) {
                            int slot = sections[k].slot;
                            int sum = (r.originX(slot) >> 4) + 3 * (r.originZ(slot) >> 4) + 5 * (r.originY(slot) >> 4);
                            if (Math.floorMod(sum, count) != part) continue;
                            assertEquals(k, at);
                            at = index.next(at);
                        }
                        assertEquals(-1, at);
                    }
                }
            }
        }
    }

    @Test
    void onlyCoveredSlotsAtExactlyTheSameCameraAndFormatCanReuseOffsets() {
        ShadowOffsets o = new ShadowOffsets();
        Region a = new Region(0);
        Region b = new Region(0);
        assertFalse(o.matches(0, 0, 0, false));
        o.replace(1, 2, 3, false);
        o.start(a);
        for (int i = 0; i < 256; i += 3) o.add(a, i);
        for (int i = 0; i < 256; i++) {
            assertEquals(i % 3 == 0, o.covers(a, i));
            assertFalse(o.covers(b, i));
        }
        assertTrue(o.matches(1, 2, 3, false));
        assertFalse(o.matches(1, 2, 3, true));
        assertFalse(o.matches(1, 2, Math.nextUp(3.0), false));
        assertFalse(o.matches(1, -2, 3, false));
        assertFalse(o.matches(0, 2, 3, false));
        o.replace(1, 2, 3, false);
        assertFalse(o.covers(a, 255));
        o.start(a);
        assertFalse(o.covers(a, 0));
        o.add(a, 64);
        assertTrue(o.covers(a, 64));
    }
}
