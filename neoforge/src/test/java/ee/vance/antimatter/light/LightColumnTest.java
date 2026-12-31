package ee.vance.antimatter.light;

import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.fail;

class LightColumnTest {
    @Test
    void fullColumnKeepsEachMarkOncePerPass() {
        int sky = check(-23, 51, IntStream.range(-5, 21).toArray());
        int block = check(-23, 51, IntStream.range(-5, 21).toArray());
        int enable = check(-23, 51, IntStream.range(-4, 20).toArray());
        assertEquals(738, sky + block + enable);
    }

    @Test
    void sparseMasksPreserveTheFirstVisitOrderIncludingGaps() {
        check(0, 0, new int[]{-5, -3, -2, -1, 0, 2, 3, 6, 9, 16});
        Random random = new Random(142);
        for (int i = 0; i < 256; i++) {
            int[] ys = IntStream.range(-20, 45).filter(y -> random.nextBoolean()).toArray();
            check(random.nextInt(200) - 100, random.nextInt(200) - 100, ys);
        }
    }

    @Test
    void unexpectedOrderAndDisjointRangesUseTheOriginalMark() {
        for (int y : new int[]{-3, -1, 0, 3, 4, 93}) {
            assertFalse(LightColumn.markNew(3, y, 1, 0, (x, row, z) -> fail("unexpected partial mark")));
        }
    }

    private static int check(int x, int z, int[] ys) {
        var wanted = new LinkedHashSet<Long>();
        var actual = new ArrayList<Long>();
        LightColumn.Marker marker = (sx, sy, sz) -> actual.add(SectionPos.asLong(sx, sy, sz));
        for (int i = 0; i < ys.length; i++) {
            int y = ys[i];
            boolean full = i == 0 || !LightColumn.markNew(x, y, z, ys[i - 1], marker);
            for (int sz = z - 1; sz <= z + 1; sz++) {
                for (int sx = x - 1; sx <= x + 1; sx++) {
                    for (int sy = y - 1; sy <= y + 1; sy++) {
                        wanted.add(SectionPos.asLong(sx, sy, sz));
                        if (full) marker.dirty(sx, sy, sz);
                    }
                }
            }
        }
        assertEquals(List.copyOf(wanted), actual);
        return actual.size();
    }
}
