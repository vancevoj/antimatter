package ee.vance.antimatter.worldgen;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A reused PosRandom draws what vanilla's new XoroshiroRandomSource from {@code XoroshiroPositionalRandomFactory.at}
 * draws, bit for bit: the three floats of an ore vein block and the gradient's float, plus every other draw.
 * {@code main} runs the same check without JUnit (standalone against the game classes, no game).
 */
class PosRandomTest {
    @Test
    void sameAsVanilla() throws Exception {
        assertEquals("", check(1_000_000, 20261223L));
    }

    /** Empty when every case matches, else the first difference. */
    static String check(int cases, long seed) throws Exception {
        // the accessor mixin reads these two fields by name
        XoroshiroRandomSource.XoroshiroPositionalRandomFactory.class.getDeclaredField("seedLo");
        XoroshiroRandomSource.XoroshiroPositionalRandomFactory.class.getDeclaredField("seedHi");
        SplittableRandom r = new SplittableRandom(seed);
        PosRandom mine = new PosRandom();
        for (int t = 0; t < cases; t++) {
            int span = t % 3 == 0 ? 1 << 25 : t % 3 == 1 ? 1 << 12 : 64;
            int x = r.nextInt(-span, span);
            int y = r.nextInt(-2048, 2048);
            int z = r.nextInt(-span, span);
            long lo = r.nextLong();
            long hi = r.nextLong();
            if (t % 1000 == 7) {
                // the all-zero state guard
                lo = Mth.getSeed(x, y, z);
                hi = 0L;
            }
            PositionalRandomFactory f = new XoroshiroRandomSource.XoroshiroPositionalRandomFactory(lo, hi);
            RandomSource v = f.at(x, y, z);
            RandomSource m = mine.at(lo, hi, x, y, z);
            for (int k = 0; k < 3; k++) {
                float a = v.nextFloat();
                float b = m.nextFloat();
                if (Float.floatToRawIntBits(a) != Float.floatToRawIntBits(b)) {
                    return "case " + t + " float " + k + ": " + a + " vs " + b;
                }
            }
            String d = extra(t, v, m);
            if (d != null) {
                return "case " + t + " " + d;
            }
        }
        return "";
    }

    private static String extra(int t, RandomSource v, RandomSource m) {
        switch (t % 9) {
            case 0 -> {
                if (v.nextLong() != m.nextLong()) return "nextLong";
            }
            case 1 -> {
                if (v.nextInt() != m.nextInt()) return "nextInt";
            }
            case 2 -> {
                int bound = 1 + (t * 7919 & 0x7FFFFFF);
                if (v.nextInt(bound) != m.nextInt(bound)) return "nextInt(" + bound + ")";
            }
            case 3 -> {
                if (Double.doubleToRawLongBits(v.nextDouble()) != Double.doubleToRawLongBits(m.nextDouble())) return "nextDouble";
            }
            case 4 -> {
                if (v.nextBoolean() != m.nextBoolean()) return "nextBoolean";
            }
            case 5 -> {
                for (int k = 0; k < 3; k++) {
                    if (Double.doubleToRawLongBits(v.nextGaussian()) != Double.doubleToRawLongBits(m.nextGaussian())) return "nextGaussian " + k;
                }
            }
            case 6 -> {
                long s = t * 0x9E3779B97F4A7C15L;
                v.nextGaussian();
                m.nextGaussian();
                v.setSeed(s);
                m.setSeed(s);
                if (Double.doubleToRawLongBits(v.nextGaussian()) != Double.doubleToRawLongBits(m.nextGaussian())) return "setSeed gaussian";
                if (Float.floatToRawIntBits(v.nextFloat()) != Float.floatToRawIntBits(m.nextFloat())) return "setSeed float";
            }
            case 7 -> {
                if (v.fork().nextLong() != m.fork().nextLong()) return "fork";
                if (v.forkPositional().at(t, -t, 3).nextLong() != m.forkPositional().at(t, -t, 3).nextLong()) return "forkPositional";
            }
            default -> {
                v.consumeCount(t % 5);
                m.consumeCount(t % 5);
                if (v.nextIntBetweenInclusive(-5, 1000) != m.nextIntBetweenInclusive(-5, 1000)) return "consume/between";
            }
        }
        return null;
    }

    public static void main(String[] args) throws Exception {
        int n = args.length > 0 ? Integer.parseInt(args[0]) : 1_000_000;
        long t0 = System.nanoTime();
        String d = check(n, args.length > 1 ? Long.parseLong(args[1]) : 20261223L);
        System.out.println((d.isEmpty() ? "PosRandom OK: " + n + " cases equal to vanilla" : "PosRandom DIFF: " + d)
                + " (" + (System.nanoTime() - t0) / 1_000_000 + " ms)");
        if (!d.isEmpty()) System.exit(1);
    }
}
