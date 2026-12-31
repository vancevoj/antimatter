package ee.vance.antimatter.mesher;

import java.util.Arrays;

/**
 * The biome blend of one section compile with every sample taken once. Vanilla's {@code ClientLevel.calculateBlockTint}
 * averages {@code (2r+1)^2} samples (biome lookup, then the colour resolver at that column) for each tinted position it
 * has not cached yet, so neighbouring blocks repeat most of their neighbours' lookups. Here each sample of the section
 * (plus the blend margin, plus one layer below and above) is computed once per compile and per colour resolver, the
 * biome once per position for all resolvers, and the average is vanilla's: integer channel sums divided by the sample
 * count, so the result is the same int. Positions outside the grid are computed directly, as vanilla does.
 *
 * <p>Plain Java (no game classes) so a standalone check can drive it with made-up samples. Generation stamps mark what
 * the current compile has computed; nothing carries over from one compile to the next.
 */
public abstract class TintGrid {
    /** Grass, foliage, water. */
    public static final int SLOTS = 3;
    /** The section's 16 layers plus one below and one above (a double plant's top asks for the block below). */
    private static final int LAYERS = 18;

    private int r = -1;
    private int w;
    private int x0;
    private int y0;
    private int z0;
    private int gen;
    private final int[][] color = new int[SLOTS][];
    private final int[][] colorStamp = new int[SLOTS][];
    private Object[] biome;
    private int[] biomeStamp;
    private boolean biomesHeld;

    /** The biome at a position (vanilla: {@code getBiome(pos).value()}). */
    protected abstract Object biomeAt(int x, int y, int z);

    /** The resolver of {@code slot} for that biome at that column (vanilla: {@code resolver.getColor(biome, x, z)}). */
    protected abstract int colorOf(int slot, Object biome, int x, int z);

    /** Starts one compile of the section at block origin {@code ox, oy, oz} with blend radius {@code radius} (1 or more). */
    protected final void reset(int ox, int oy, int oz, int radius) {
        if (radius != r) {
            r = radius;
            w = 16 + 2 * radius;
            int n = w * w * LAYERS;
            Arrays.fill(color, null);
            Arrays.fill(colorStamp, null);
            biome = new Object[n];
            biomeStamp = new int[n];
            biomesHeld = false;
            gen = 0;
        }
        x0 = ox - radius;
        y0 = oy - 1;
        z0 = oz - radius;
        if (++gen == 0) {
            // after 2^32 compiles: forget every stamp once
            Arrays.fill(biomeStamp, 0);
            for (int[] s : colorStamp) {
                if (s != null) {
                    Arrays.fill(s, 0);
                }
            }
            gen = 1;
        }
    }

    /** Ends the compile: drops the biome references (the arrays stay for the next compile of this thread). */
    protected final void release() {
        if (biomesHeld) {
            Arrays.fill(biome, null);
            biomesHeld = false;
        }
    }

    /** The radius this grid was set up for (-1 before the first compile). */
    public final int radius() {
        return r;
    }

    /** Vanilla's blended colour at {@code x, y, z} for {@code slot}: the same integer sums and divisions. */
    public final int blend(int slot, int x, int y, int z) {
        int rad = r;
        int side = rad * 2 + 1;
        int n = side * side;
        int k = 0;
        int l = 0;
        int i1 = 0;
        for (int dz = -rad; dz <= rad; dz++) {
            for (int dx = -rad; dx <= rad; dx++) {
                int c = sample(slot, x + dx, y, z + dz);
                k += (c & 0xFF0000) >> 16;
                l += (c & 0xFF00) >> 8;
                i1 += c & 0xFF;
            }
        }
        return (k / n & 0xFF) << 16 | (l / n & 0xFF) << 8 | i1 / n & 0xFF;
    }

    private int sample(int slot, int x, int y, int z) {
        int gx = x - x0;
        int gy = y - y0;
        int gz = z - z0;
        int wd = w;
        if ((gx | gy | gz) < 0 || gx >= wd || gz >= wd || gy >= LAYERS) {
            return colorOf(slot, biomeAt(x, y, z), x, z);
        }
        int idx = (gy * wd + gz) * wd + gx;
        int g = gen;
        int[] st = colorStamp[slot];
        if (st == null) {
            st = colorStamp[slot] = new int[wd * wd * LAYERS];
            color[slot] = new int[wd * wd * LAYERS];
        } else if (st[idx] == g) {
            return color[slot][idx];
        }
        Object b;
        if (biomeStamp[idx] == g) {
            b = biome[idx];
        } else {
            b = biomeAt(x, y, z);
            biome[idx] = b;
            biomeStamp[idx] = g;
            biomesHeld = true;
        }
        int c = colorOf(slot, b, x, z);
        color[slot][idx] = c;
        st[idx] = g;
        return c;
    }
}
