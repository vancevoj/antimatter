package ee.vance.antimatter.chunks;

import net.minecraft.util.CrudeIncrementalIntIdentityHashBiMap;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** chunks.regionCopies: a kept copy is taken only when it reads the same value at every position as the section now. */
class RegionCopiesTest {
    private static boolean readsSame(PalettedContainer<String> a, PalettedContainer<String> b) {
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    if (a.get(x, y, z) != b.get(x, y, z)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    @Test
    void sameOnlyWhenEveryPositionReadsTheSame() throws Throwable {
        int hits = 0, misses = 0;
        for (int seed = 0; seed < 40; seed++) {
            Random r = new Random(seed);
            int kinds = 2 + r.nextInt(seed % 4 == 0 ? 300 : 20);
            CrudeIncrementalIntIdentityHashBiMap<String> reg = CrudeIncrementalIntIdentityHashBiMap.create(kinds);
            String[] v = new String[kinds];
            for (int i = 0; i < kinds; i++) {
                v[i] = new String("s" + i);
                reg.add(v[i]);
            }
            PalettedContainer<String> live = new PalettedContainer<>(reg, v[0], PalettedContainer.Strategy.SECTION_STATES);
            PalettedContainer<String> kept = null;
            for (int step = 0; step < 3000; step++) {
                int x = r.nextInt(16), y = r.nextInt(16), z = r.nextInt(16);
                switch (r.nextInt(6)) {
                    case 0, 1 -> live.set(x, y, z, v[r.nextInt(kinds)]);
                    case 2 -> {
                        String old = live.get(x, y, z);
                        live.set(x, y, z, v[r.nextInt(kinds)]);
                        if (r.nextBoolean()) {
                            live.set(x, y, z, old); // changed and put back: the same blocks again
                        }
                    }
                    default -> {
                        if (kept == null || r.nextInt(4) == 0) {
                            kept = live.copy();
                        }
                        boolean expect = readsSame(live, kept);
                        boolean got;
                        try {
                            got = RegionCopies.same(live, kept);
                        } catch (ClassCastException | IllegalStateException e) {
                            got = false;
                        }
                        if (got) {
                            assertEquals(true, expect, "a copy taken that reads differently, seed " + seed + " step " + step);
                            hits++;
                        } else {
                            misses++;
                        }
                    }
                }
            }
        }
        // the check must also say yes often enough to matter
        assertEquals(true, hits > 1000, "hits " + hits + " misses " + misses);
    }
}
