package rip.antimatter.land;

import rip.antimatter.api.LandBridge;

import java.util.Arrays;
import java.util.function.Function;

/**
 * The pictures of the land's skins on one sheet, for shader packs: a column of squares, one for each skin ({@link LandSkin}), with its coarser copies. Every point says how
 * much brighter or darker it is than the mean of its picture, so a colour times that stays what it was from far away, and the packs get the colours they always had. A 128 is
 * as bright as the mean. The last number is how much covers what lies below: only grass hanging over the side of its block has holes.
 */
final class LandSheet {
    private static final int SMALLEST = 16, LARGEST = 64;
    /** How dark it is between leaves (land.fsh). */
    private static final double BETWEEN = .42;

    private LandSheet() {
    }

    /** @param pictures a block's picture by its name, as many lines as it has points in a line, each alpha, red, green and blue from the highest byte on; null: there is none */
    static LandBridge.Skins make(Object of, Function<String, int[]> pictures) {
        int[][] found = new int[LandSkin.COUNT][];
        int size = SMALLEST;
        for (int i = 0; i < found.length; i++) {
            String name = LandSkin.picture(i);
            found[i] = name == null ? null : pictures.apply(name);
            if (found[i] != null) size = Math.max(size, side(found[i]));
        }
        size = Math.min(LARGEST, Integer.highestOneBit(size));
        int levels = Integer.numberOfTrailingZeros(size) + 1;
        int[][] out = new int[levels][];
        out[0] = new int[size * size * found.length];
        Arrays.fill(out[0], 0xFF808080);
        for (int i = 0; i < found.length; i++) if (found[i] != null) square(out[0], i * size * size, size, found[i], i);
        for (int l = 1; l < levels; l++) out[l] = half(out[l - 1], size >> l - 1);
        return new LandBridge.Skins(of, size, found.length, out);
    }

    private static int side(int[] picture) {
        return (int) Math.sqrt(picture.length);
    }

    private static void square(int[] to, int at, int size, int[] picture, int skin) {
        int from = side(picture);
        double[][] c = new double[size * size][4];
        double[] mean = new double[3];
        int seen = 0;
        boolean holes = LandSkin.leaves(skin), over = skin == LandSkin.FRINGE;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int p = picture[y * from / size * from + x * from / size];
                double[] v = c[y * size + x];
                for (int k = 0; k < 3; k++) v[k] = p >> 16 - 8 * k & 255;
                v[3] = p >>> 24 >= 26 ? 1 : 0; // the game draws what is at least a tenth there
                if (v[3] == 0) continue;
                for (int k = 0; k < 3; k++) mean[k] += v[k];
                seen++;
            }
        }
        for (int k = 0; k < 3; k++) mean[k] = Math.max(8, mean[k] / Math.max(1, seen));
        double whole = seen / (double) (size * size), all = holes ? whole + (1 - whole) * BETWEEN : 1;
        for (int i = 0; i < c.length; i++) {
            int n = (!over || c[i][3] > 0 ? 255 : 0) << 24;
            for (int k = 0; k < 3; k++) {
                double f = c[i][3] > 0 ? c[i][k] / mean[k] : holes ? BETWEEN : 1;
                n |= (int) rip.antimatter.plain.Old.clamp(Math.round(f / all * 128), 0, 255) << 8 * k; // red is the lowest byte
            }
            to[at + i] = n;
        }
    }

    /** Four points to one, each square for itself. */
    private static int[] half(int[] from, int size) {
        int to = size / 2, rows = from.length / size / 2;
        int[] out = new int[to * rows];
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < to; x++) {
                int a = from[y * 2 * size + x * 2], b = from[y * 2 * size + x * 2 + 1], c = from[(y * 2 + 1) * size + x * 2], d = from[(y * 2 + 1) * size + x * 2 + 1], n = 0;
                for (int s = 0; s < 32; s += 8) n |= ((a >>> s & 255) + (b >>> s & 255) + (c >>> s & 255) + (d >>> s & 255) + 2 >> 2) << s;
                out[y * to + x] = n;
            }
        }
        return out;
    }
}
