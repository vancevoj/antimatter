package ee.vance.antimatter.light;

import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The remesh set for received light data equals vanilla's own rule (aroundAndAtBlockPos of every changed value). */
class LightRemeshTest {
    private static int nib(byte[] d, int fill, int i) {
        return d == null ? fill : (d[i >> 1] >> ((i & 1) << 2)) & 15;
    }

    @Test
    void marksEqualVanillaRule() {
        Random r = new Random(42);
        for (int round = 0; round < 400; round++) {
            byte[] a = new byte[2048];
            r.nextBytes(a);
            byte[] b = a.clone();
            int edits = r.nextInt(6);
            for (int k = 0; k < edits; k++) {
                int i = r.nextInt(4096);
                // force edits onto faces, edges and corners often
                if (r.nextBoolean()) {
                    int x = r.nextBoolean() ? 0 : 15;
                    int y = r.nextInt(16);
                    int z = r.nextBoolean() ? 0 : 15;
                    i = y << 8 | z << 4 | x;
                }
                int v = (nib(b, 0, i) + 1 + r.nextInt(15)) & 15;
                int bi = i >> 1;
                int sh = (i & 1) << 2;
                b[bi] = (byte) ((b[bi] & ~(15 << sh)) | (v << sh));
            }
            byte[] da = round % 7 == 0 ? null : a;
            int fa = round % 7 == 0 ? r.nextInt(16) : 0;
            boolean[] mark = new boolean[27];
            int changed = LightRemesh.diff(da, fa, b, 0, mark);
            Set<Long> want = new HashSet<>();
            int count = 0;
            for (int i = 0; i < 4096; i++) {
                if (nib(da, fa, i) != nib(b, 0, i)) {
                    count++;
                    SectionPos.aroundAndAtBlockPos(16 + (i & 15), 16 + (i >> 8), 16 + ((i >> 4) & 15), want::add);
                }
            }
            Set<Long> got = new HashSet<>();
            for (int k = 0; k < 27; k++) {
                if (mark[k]) {
                    got.add(SectionPos.asLong(1 + k / 9 - 1, 1 + (k / 3) % 3 - 1, 1 + k % 3 - 1));
                }
            }
            assertEquals(count, changed, "changed count, round " + round);
            assertEquals(want, got, "marked sections, round " + round);
            assertEquals(mask(mark), LightRows.mask(da, fa, b, 0), "row mask, round " + round);
        }
    }

    @Test
    void everySingleChangedNibbleMatchesVanillaIncludingAllCorners() {
        byte[] data = new byte[2048];
        for (int i = 0; i < 4096; i++) {
            data[i >> 1] = (byte) (8 << ((i & 1) * 4));
            int[] want = {0};
            SectionPos.aroundAndAtBlockPos(i & 15, i >> 8, (i >> 4) & 15, section -> {
                int bit = (SectionPos.x(section) + 1) * 9 + (SectionPos.y(section) + 1) * 3 + SectionPos.z(section) + 1;
                want[0] |= 1 << bit;
            });
            assertEquals(want[0], LightRows.mask(null, 0, data, 0), "position " + i);
            data[i >> 1] = 0;
        }
    }

    @Test
    void packedAndUnallocatedLayersGiveTheSameMarksInBothDirections() {
        byte[] data = new byte[2048];
        for (int fill = 0; fill < 16; fill++) {
            Arrays.fill(data, (byte) (fill * 17));
            assertEquals(0, LightRows.mask(data, 0, null, fill));
            assertEquals(0, LightRows.mask(null, fill, null, fill));
            assertEquals(0, LightRows.mask(data, 0, data.clone(), fill));
            assertEquals((1 << 27) - 1, LightRows.mask(null, fill, null, fill ^ 1));
            assertEquals((1 << 27) - 1, LightRows.mask(data, 0, null, fill ^ 1));
            data[2047] ^= (byte) 0xf0;
            boolean[] flags = new boolean[27];
            assertEquals(1, LightRemesh.diff(data, 0, null, fill, flags));
            assertEquals(mask(flags), LightRows.mask(data, 0, null, fill));
            assertEquals(mask(flags), LightRows.mask(null, fill, data, 0));
        }
    }

    private static int mask(boolean[] flags) {
        int result = 0;
        for (int i = 0; i < flags.length; i++) {
            if (flags[i]) result |= 1 << i;
        }
        return result;
    }
}
