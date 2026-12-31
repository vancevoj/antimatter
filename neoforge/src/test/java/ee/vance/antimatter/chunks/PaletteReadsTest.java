package ee.vance.antimatter.chunks;

import net.minecraft.core.IdMapper;
import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PaletteReadsTest {
    @Test
    void allWidthsAndPadding() {
        Random random = new Random(91);
        for (int bits = 1; bits <= 32; bits++) {
            for (int size : new int[]{1, 15, 16, 17, 64, 4095, 4096, 4097}) {
                SimpleBitStorage storage = new SimpleBitStorage(bits, size);
                // Include nonzero high bits and garbage in padding. Repeat on the same instance after writes.
                for (int pass = 0; pass < 2; pass++) {
                    for (int w = 0; w < storage.getRaw().length; w++) {
                        storage.getRaw()[w] = random.nextLong();
                    }
                    for (int index = 0; index < size; index++) {
                        assertEquals(storage.get(index), PaletteReads.id(storage, index));
                    }
                }
                for (int index : new int[]{-1, size, Integer.MAX_VALUE}) {
                    var actual = assertThrows(IllegalArgumentException.class, () -> PaletteReads.id(storage, index));
                    var expected = assertThrows(IllegalArgumentException.class, () -> storage.get(index));
                    assertEquals(expected.getMessage(), actual.getMessage());
                }
            }
        }
    }

    @Test
    void livePaletteGrowthAndCopies() throws ReflectiveOperationException {
        IdMapper<Object> registry = new IdMapper<>();
        Object[] values = new Object[512];
        for (int i = 0; i < values.length; i++) {
            values[i] = new Object();
            registry.add(values[i]);
        }
        Set<String> kinds = new HashSet<>();
        for (var strategy : new PalettedContainer.Strategy[]{PalettedContainer.Strategy.SECTION_STATES, PalettedContainer.Strategy.SECTION_BIOMES}) {
            PalettedContainer<Object> section = new PalettedContainer<>(registry, values[0], strategy);
            int side = strategy == PalettedContainer.Strategy.SECTION_STATES ? 16 : 4;
            int size = side * side * side;
            for (int i = 0; i < values.length; i++) {
                int cell = i * 941 % size;
                section.getAndSetUnchecked(cell % side, cell / (side * side), cell / side % side, values[i]);
                if (i < 20 || i % 32 == 0 || i == 255 || i == values.length - 1) {
                    check(section, side, kinds);
                    check(section.copy(), side, kinds);
                }
            }
        }
        assertEquals(Set.of("LinearPalette", "HashMapPalette", "SingleValuePalette", "GlobalPalette"), kinds);
    }

    @SuppressWarnings("unchecked")
    private static void check(PalettedContainer<Object> section, int side, Set<String> kinds) throws ReflectiveOperationException {
        Field data = PalettedContainer.class.getDeclaredField("data");
        data.setAccessible(true);
        Object snapshot = data.get(section);
        Field p = snapshot.getClass().getDeclaredField("palette");
        Field b = snapshot.getClass().getDeclaredField("storage");
        p.setAccessible(true);
        b.setAccessible(true);
        Palette<Object> palette = (Palette<Object>) p.get(snapshot);
        BitStorage storage = (BitStorage) b.get(snapshot);
        kinds.add(palette.getClass().getSimpleName());
        var missing = assertThrows(RuntimeException.class, () -> palette.valueFor(Integer.MAX_VALUE));
        var actual = assertThrows(missing.getClass(), () -> PaletteReads.value(palette, Integer.MAX_VALUE));
        assertEquals(missing.getMessage(), actual.getMessage());
        for (int i = 0; i < side * side * side; i++) {
            int id = storage instanceof SimpleBitStorage simple ? PaletteReads.id(simple, i) : storage.get(i);
            Object expected = section.get(i % side, i / (side * side), i / side % side);
            assertSame(expected, PaletteReads.value(palette, id));
        }
    }
}
