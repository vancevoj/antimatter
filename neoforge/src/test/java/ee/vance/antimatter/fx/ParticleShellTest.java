package ee.vance.antimatter.fx;

import net.minecraft.core.Cursor3D;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParticleShellTest {
    @Test
    void sectionBoundariesIncludeThePadding() {
        Random r = new Random(653383);
        for (int t = 0; t < 100_000; t++) {
            int x = r.nextInt(-30_000_000, 30_000_000);
            int y = r.nextInt(-1024, 1024);
            int z = r.nextInt(-30_000_000, 30_000_000);
            int x1 = x + r.nextInt(2, 21), y1 = y + r.nextInt(2, 21), z1 = z + r.nextInt(2, 21);
            boolean local = Math.floorDiv(x, 16) == Math.floorDiv(x1, 16)
                    && Math.floorDiv(y, 16) == Math.floorDiv(y1, 16) && Math.floorDiv(z, 16) == Math.floorDiv(z1, 16);
            assertEquals(local, ParticleShell.oneSection(x, x1, y, y1, z, z1));
        }
        assertTrue(ParticleShell.oneSection(-16, -1, 0, 15, 16, 31));
        assertFalse(ParticleShell.oneSection(-16, 0, 0, 15, 16, 31));
    }

    @Test
    void exactCandidateOrderForEveryLocalBoxAndPalette() {
        int[] actual = new int[4096];
        int[] expected = new int[4096];
        for (int w = 3; w <= 16; w++) {
            for (int h = 3; h <= 16; h++) {
                for (int l = 3; l <= 16; l++) {
                    for (int flags = 0; flags <= 3; flags++) {
                        int depth = ParticleShell.depth(flags);
                        int hits = 0, tested = 0;
                        Cursor3D ref = new Cursor3D(0, 0, 0, w - 1, h - 1, l - 1);
                        while (ref.advance()) {
                            int type = ref.getNextType();
                            if (type == 3) continue;
                            tested++;
                            if (accepts(type, flags)) {
                                expected[hits++] = ref.nextX() + 16 * ref.nextY() + 256 * ref.nextZ();
                            }
                        }

                        int found = 0, checked = 0;
                        int iz = ParticleShell.inset(0, depth);
                        for (int z = iz; z < l - iz; z++) {
                            int tz = z == 0 || z == l - 1 ? 1 : 0;
                            int iy = ParticleShell.inset(tz, depth);
                            for (int y = iy; y < h - iy; y++) {
                                int tzy = tz + (y == 0 || y == h - 1 ? 1 : 0);
                                int ix = ParticleShell.inset(tzy, depth);
                                for (int x = ix; x < w - ix; x++) {
                                    int type = tzy + (x == 0 || x == w - 1 ? 1 : 0);
                                    checked++;
                                    if (accepts(type, flags)) {
                                        actual[found++] = x + 16 * y + 256 * z;
                                    }
                                }
                            }
                        }
                        assertEquals(tested - checked, ParticleShell.omitted(w, h, l, depth));
                        assertEquals(hits, found);
                        assertEquals(-1, java.util.Arrays.mismatch(expected, 0, hits, actual, 0, found));
                    }
                }
            }
        }
    }

    private static boolean accepts(int type, int flags) {
        return type == 0 || type == 1 && (flags & ParticleShell.NO_LARGE) == 0
                || type == 2 && (flags & ParticleShell.NO_PISTON) == 0;
    }
}
