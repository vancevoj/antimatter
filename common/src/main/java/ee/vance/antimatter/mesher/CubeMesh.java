package ee.vance.antimatter.mesher;

import ee.vance.antimatter.terrain.OpenSides;
import java.nio.ByteOrder;
import java.util.Arrays;

/** A section and its two-block border. No game, texture or graphics objects enter this work. */
public final class CubeMesh {
    static final int X = 1, Z = 20, Y = 400, SIZE = 8000;
    static final int[] STEP = {-Y, Y, -Z, Z, -X, X};
    static final int OPAQUE = 1, TRANSLUCENT = 2, DARK = 4;
    private static final float[] SHADE = {.5f, 1f, .8f, .8f, .6f, .6f};
    // Corner bits are x, y and z. Each row starts at the first vertex of the game's face.
    private static final int[][] CORNER = {{4, 0, 1, 5}, {7, 3, 2, 6}, {2, 3, 1, 0},
            {6, 4, 5, 7}, {6, 2, 0, 4}, {5, 1, 3, 7}};
    private static final boolean LITTLE = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;

    final byte[] shape = new byte[SIZE];
    final int[] light = new int[SIZE], uv = new int[4096 * 4];
    final int[] sources = new int[4096];
    final OpenSides sides = new OpenSides();
    boolean smooth;
    int blocks;
    public int[] data = new int[8192];
    public int words;
    public long links;

    static int cell(int x, int y, int z) { return (x + 2) + (z + 2) * Z + (y + 2) * Y; }
    private float ao(int p) { return (shape[p] & DARK) == 0 ? 1f : .2f; }
    private static int bits(float f) { return Float.floatToRawIntBits(f); }
    private static int color(float value) {
        int rgb = (int)(value * 255f) * 0x010101;
        return LITTLE ? 0xff000000 | rgb : rgb << 8 | 255;
    }

    private static int mix(int a, int b, int c, int center) {
        int total = (a == 0 ? center : a) + (b == 0 ? center : b) + (c == 0 ? center : c) + center;
        return total >> 2 & 0x00ff00ff;
    }

    /** Write positions relative to the section in the same seven-word format as Land. */
    public void build() {
        words = 0;
        links = sides.links();
        for (int i = 0; i < blocks; i++) {
            int k = sources[i], x = k & 15, y = k >> 8, z = k >> 4 & 15;
            int p = cell(x, y, z);
            for (int side = 0; side < 6; side++) {
                int face = p + STEP[side];
                if ((shape[face] & OPAQUE) == 0) quad(face, side, k * 4, x, y, z);
            }
        }
    }

    private void quad(int face, int side, int icon, int x, int y, int z) {
        if (words + 28 > data.length) data = Arrays.copyOf(data, data.length * 2);
        int[] out = data;
        float shade = SHADE[side];
        int base = light[face], flat = color(shade);
        for (int corner : CORNER[side]) {
            int dx = corner & 1, dy = corner >> 1 & 1, dz = corner >> 2;
            int u = side < 4 ? dx : dz, v = side < 2 ? dz : 1 - dy;
            int rgb = flat, lit = base;
            if (smooth) {
                int a = (side < 4 ? X : Z) * (2 * u - 1);
                int b = side < 2 ? Z * (2 * dz - 1) : Y * (2 * dy - 1);
                // A blocked corner inherits its horizontal neighbor. The test block
                // for each edge is one step farther out than the light sample.
                int next = face + STEP[side];
                int ab = ((shape[next + a] | shape[next + b]) & TRANSLUCENT) == 0 ? face + a : face + a + b;
                lit = mix(light[face + a], light[face + b], light[ab], base);
                rgb = color(shade * ((ao(face) + ao(face + a) + ao(face + b) + ao(ab)) * .25f));
            }
            if (side == 2 || side == 5) u = 1 - u;
            out[words++] = bits(x + dx);
            out[words++] = bits(y + dy);
            out[words++] = bits(z + dz);
            out[words++] = rgb;
            out[words++] = uv[icon + u];
            out[words++] = uv[icon + 2 + v];
            out[words++] = lit;
        }
    }
}
