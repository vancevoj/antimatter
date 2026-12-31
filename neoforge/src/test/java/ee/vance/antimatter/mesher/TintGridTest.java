package ee.vance.antimatter.mesher;

import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The compile-scoped blend gives the int vanilla's calculateBlockTint loop gives, for every radius, inside and outside
 * the section's grid, with the world changing between compiles (no value survives a compile).
 */
class TintGridTest {
    @Test
    void sameAsVanillaLoop() {
        assertEquals("", check(200, 20261223L));
    }

    /** Made-up world: biome per 4x4x4 cell, colours with alpha bits set, both changing with {@code version}. */
    static final class Fake extends TintGrid {
        int version;
        long samples;

        Object biomeAt(int x, int y, int z, boolean count) {
            if (count) samples++;
            return (int) (mix((x >> 2) * 73856093L ^ (y >> 2) * 19349663L ^ (z >> 2) * 83492791L ^ version) & 63);
        }

        @Override
        protected Object biomeAt(int x, int y, int z) {
            return biomeAt(x, y, z, true);
        }

        @Override
        protected int colorOf(int slot, Object biome, int x, int z) {
            return (int) mix(((Integer) biome) * 31L + slot * 1000003L + x * 7919L + z * 104729L + version);
        }

        void start(int ox, int oy, int oz, int r) {
            reset(ox, oy, oz, r);
        }

        void stop() {
            release();
        }

        int vanilla(int slot, int x, int y, int z, int i) {
            int j = (i * 2 + 1) * (i * 2 + 1);
            int k = 0;
            int l = 0;
            int i1 = 0;
            for (int cy = y; cy <= y; cy++) {
                for (int cz = z - i; cz <= z + i; cz++) {
                    for (int cx = x - i; cx <= x + i; cx++) {
                        int j1 = colorOf(slot, biomeAt(cx, cy, cz, false), cx, cz);
                        k += (j1 & 0xFF0000) >> 16;
                        l += (j1 & 0xFF00) >> 8;
                        i1 += j1 & 0xFF;
                    }
                }
            }
            return (k / j & 0xFF) << 16 | (l / j & 0xFF) << 8 | i1 / j & 0xFF;
        }
    }

    static long mix(long z) {
        z = (z ^ z >>> 30) * 0xBF58476D1CE4E5B9L;
        z = (z ^ z >>> 27) * 0x94D049BB133111EBL;
        return z ^ z >>> 31;
    }

    static String check(int compiles, long seed) {
        SplittableRandom r = new SplittableRandom(seed);
        Fake g = new Fake();
        long asked = 0;
        long vanillaLookups = 0;
        for (int c = 0; c < compiles; c++) {
            int radius = c < 100 ? 1 + (c & 1) : 1 + r.nextInt(7);
            int ox = r.nextInt(-100000, 100000) << 4;
            int oy = r.nextInt(-4, 20) << 4;
            int oz = r.nextInt(-100000, 100000) << 4;
            if (c % 10 == 3) {
                ox = oy = oz = 0; // same section again: only the changed world may show
            }
            g.version = c;
            g.start(ox, oy, oz, radius);
            for (int y = -2; y < 18; y++) {
                for (int z = -1; z < 17; z++) {
                    for (int x = -1; x < 17; x++) {
                        for (int slot = 0; slot < TintGrid.SLOTS; slot++) {
                            if (((x ^ z ^ y ^ slot) & 3) == 0 || slot == 2) {
                                int a = g.blend(slot, ox + x, oy + y, oz + z);
                                int b = g.vanilla(slot, ox + x, oy + y, oz + z, radius);
                                asked++;
                                vanillaLookups += (2L * radius + 1) * (2L * radius + 1);
                                if (a != b) {
                                    return "compile " + c + " r=" + radius + " slot " + slot + " at " + x + "," + y + "," + z + ": " + a + " vs " + b;
                                }
                            }
                        }
                    }
                }
            }
            g.stop();
        }
        System.out.println("TintGrid: " + asked + " tints in " + compiles + " compiles, " + g.samples + " biome lookups (vanilla's loop: "
                + vanillaLookups + ")");
        return "";
    }

    public static void main(String[] args) {
        String d = check(args.length > 0 ? Integer.parseInt(args[0]) : 200, 20261223L);
        System.out.println(d.isEmpty() ? "TintGrid OK: same ints as vanilla's loop" : "TintGrid DIFF: " + d);
        if (!d.isEmpty()) System.exit(1);
    }
}
