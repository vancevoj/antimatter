package ee.vance.antimatter.chunks;

import net.minecraft.core.IdMapper;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** The fast pack gives vanilla's palette list (same objects, same order) and the same packed longs. */
class PackFastTest {
    @Test
    void sameAsVanilla() throws Throwable {
        IdMapper<String> registry = new IdMapper<>();
        String[] values = new String[600];
        for (int i = 0; i < values.length; i++) {
            values[i] = "v" + i;
            registry.add(values[i]);
        }
        SplittableRandom r = new SplittableRandom(7);
        int fast = 0;
        for (int t = 0; t < 3000; t++) {
            PalettedContainer.Strategy strategy = t % 5 == 0 ? PalettedContainer.Strategy.SECTION_BIOMES : PalettedContainer.Strategy.SECTION_STATES;
            PalettedContainer<String> c = new PalettedContainer<>(registry, values[r.nextInt(values.length)], strategy);
            int distinct = 1 + r.nextInt(t % 7 == 0 ? 400 : 40);
            int writes = r.nextInt(5000);
            int side = strategy == PalettedContainer.Strategy.SECTION_BIOMES ? 4 : 16;
            int base = r.nextInt(values.length - distinct);
            for (int w = 0; w < writes; w++) {
                // runs of equal values, like real sections
                String v = values[base + r.nextInt(distinct)];
                int len = 1 + r.nextInt(30);
                int x = r.nextInt(side), y = r.nextInt(side), z = r.nextInt(side);
                for (int k = 0; k < len && x < side; k++, x++) {
                    c.getAndSetUnchecked(x, y, z, v);
                }
            }
            PalettedContainerRO.PackedData<String> mine = PackFast.fastPack(c, registry, strategy);
            PalettedContainerRO.PackedData<String> theirs = c.pack(registry, strategy);
            if (mine == null) {
                continue; // wide (global) palette: vanilla's path
            }
            fast++;
            assertEquals(theirs.paletteEntries().size(), mine.paletteEntries().size(), "palette size, case " + t);
            for (int i = 0; i < mine.paletteEntries().size(); i++) {
                assertSame(theirs.paletteEntries().get(i), mine.paletteEntries().get(i), "palette entry " + i + ", case " + t);
            }
            assertArrayEquals(theirs.storage().map(LongStream::toArray).orElse(null), mine.storage().map(LongStream::toArray).orElse(null), "storage, case " + t);
        }
        assertNotNull(PackFast.class);
        System.out.println("PackFastTest: " + fast + " of 3000 containers on the fast path, all equal to vanilla");
    }
}
