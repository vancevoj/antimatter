package ee.vance.antimatter.sim;

import it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import it.unimi.dsi.fastutil.longs.LongIterator;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The z-run walk visits exactly the keys vanilla's whole-column walk accepts, in the same order. */
class SectionRunTest {
    @Test
    void runWalkMatchesColumnWalk() {
        SplittableRandom r = new SplittableRandom(7);
        for (int round = 0; round < 2000; round++) {
            LongAVLTreeSet ids = new LongAVLTreeSet();
            int n = r.nextInt(1, 400);
            for (int i = 0; i < n; i++) {
                ids.add(SectionPos.asLong(r.nextInt(-4, 5), r.nextInt(-5, 20), r.nextInt(-12, 13)));
            }
            int x = r.nextInt(-4, 5), y0 = r.nextInt(-6, 20), y1 = y0 + r.nextInt(0, 4);
            int z0 = r.nextInt(-12, 13), z1 = z0 + r.nextInt(0, 5);
            List<Long> want = new ArrayList<>(), got = new ArrayList<>();
            LongIterator a = ids.subSet(SectionPos.asLong(x, 0, 0), SectionPos.asLong(x, -1, -1) + 1L).iterator();
            while (a.hasNext()) {
                long k = a.nextLong();
                if (SectionPos.y(k) >= y0 && SectionPos.y(k) <= y1 && SectionPos.z(k) >= z0 && SectionPos.z(k) <= z1) {
                    want.add(k);
                }
            }
            long end = EntityQuery.runEnd(x, z0, z1);
            LongIterator b = EntityQuery.runIterator(ids, x, z0, z1);
            while (b.hasNext()) {
                long k = b.nextLong();
                if (k > end) {
                    break;
                }
                if (SectionPos.y(k) >= y0 && SectionPos.y(k) <= y1 && SectionPos.z(k) >= z0 && SectionPos.z(k) <= z1) {
                    got.add(k);
                }
            }
            assertEquals(want, got, "round " + round + " x " + x + " z " + z0 + ".." + z1);
        }
    }
}
