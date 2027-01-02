package rip.antimatter.land;

import java.util.Arrays;

/**
 * Four saved chunks with all of their blocks, as the game would draw them: the models, pictures and light it has for them ({@link LandModels}), seen from far away.
 *
 * <p>A corner is eight numbers: its place from the corner of the piece, its color, its place in the picture of all blocks, its light, and its {@link LandKind} with the side it is on.
 */
final class LandClose {
    static final int WORDS = 8;
    private static final int[] DX = {0, 0, 0, 0, -1, 1}, DY = {-1, 1, 0, 0, 0, 0}, DZ = {0, 0, -1, 1, 0, 0};

    static final class Made {
        final long key;
        final int[][] data;
        final int[] words;

        Made(long key, int[][] data, int[] words) {
            this.key = key;
            this.data = data;
            this.words = words;
        }

        long bytes() {
            return (words[0] + words[1]) * 4L;
        }
    }

    final long key;
    private final LandSaved[] chunks;
    private final int x0, z0;
    private int deepest;
    /** What is to be drawn: five bits of x and z, then y. */
    private int[] list = new int[4096];
    private int listed, done;
    private final int[][] data = {new int[1 << 16], new int[1 << 12]};
    private final int[] used = new int[2];
    private byte[][] kinds = {new byte[2048], new byte[128]};
    private final int[] faces = new int[2];
    /** Corners in front of what the models made: the dark ones. */
    private int dark;
    private float[] plain;

    /** @param chunks four by four of them, the piece in the middle */
    LandClose(long key, LandSaved[] chunks) {
        this.key = key;
        this.chunks = chunks;
        x0 = LandKey.x(key) * LandKey.SIZE;
        z0 = LandKey.z(key) * LandKey.SIZE;
    }

    private LandSaved chunk(int x, int z) {
        return chunks[((z - z0 >> 4) + 1) * 4 + (x - x0 >> 4) + 1];
    }

    char block(int x, int y, int z) {
        return chunk(x, z).block(x, y, z);
    }

    int biome(int x, int z) {
        return chunk(x, z).biome(x, z);
    }

    /** As the game has it for its chunks: of the sky from the 21st bit on, of lamps from the fifth. */
    int light(int x, int y, int z, int least) {
        LandSaved c = chunk(x, z);
        int sky = c.sky(x, y, z), lamp = c.lamp(x, y, z);
        if ((LandModels.of(c.block(x, y, z)) & LandModels.BORROWS) != 0) {
            for (int i = 1; i < 6; i++) { // slabs, stairs and farmland take the light around them
                LandSaved o = chunk(x + DX[i], z + DZ[i]);
                sky = Math.max(sky, o.sky(x + DX[i], y + DY[i], z + DZ[i]));
                lamp = Math.max(lamp, o.lamp(x + DX[i], y + DY[i], z + DZ[i]));
            }
        }
        return sky << 20 | Math.max(lamp, least) << 4;
    }

    private static boolean full(char code) {
        return code != 0 && (LandModels.of(code) & LandModels.FULL) != 0;
    }

    /** A roof thinner than this over more air than that is no ground: a bridge, a platform or an island in the air. Whoever looks sees what is below it. */
    private static final int ROOF = 12, ROOM = 6;

    /** The lowest surface of a chunk. Below it only what light of the sky or water reaches is looked at, and no cave. */
    private static int ground(LandSaved c) {
        int least = 256;
        for (int z = 0; z < 16; z += 3) {
            for (int x = 0; x < 16; x += 3) {
                int s = 15;
                while (s > 0 && c.blocks[s] == null) s--;
                int y = s * 16 + 15;
                y = down(c, x, y, z, false);
                while (y > 0) {
                    int under = down(c, x, y, z, true);
                    if (y - under >= ROOF || under == 0) break;
                    int next = down(c, x, under, z, false);
                    if (under - next < ROOM) break;
                    y = next;
                }
                least = Math.min(least, y);
            }
        }
        return least - 1;
    }

    /** The next place from here down where something stands, or does not. */
    private static int down(LandSaved c, int x, int y, int z, boolean stands) {
        while (y > 0 && (LandModels.of(c.block(x, y, z)) & LandModels.STANDS) != 0 == stands) y--;
        return y;
    }

    /** Whoever looks from outside may see into this place. */
    private boolean open(int x, int y, int z) {
        LandSaved c = chunk(x, z);
        char code = c.block(x, y, z);
        return !full(code) && (y >= c.deep || c.sky(x, y, z) > 0 || code != 0 && (LandModels.of(code) & LandModels.LIQUID) != 0);
    }

    private boolean seen(int x, int y, int z, boolean deep) {
        for (int i = 0; i < 6; i++) {
            int bx = x + DX[i], by = y + DY[i], bz = z + DZ[i];
            if (deep ? open(bx, by, bz) : !full(block(bx, by, bz))) return true;
        }
        return false;
    }

    /** Finds out what there is to draw. Any worker. */
    void prepare() {
        plain = LandModels.plain();
        deepest = 0;
        for (LandSaved c : chunks) {
            if (c.deep == LandSaved.UNKNOWN) c.deep = ground(c);
            deepest = Math.max(deepest, c.deep);
        }
        for (int c = 0; c < 4; c++) {
            LandSaved chunk = chunks[(c >> 1) * 4 + 5 + (c & 1)];
            int cx = (c & 1) * 16, cz = (c >> 1) * 16;
            for (int s = 0; s < 16; s++) {
                char[] blocks = chunk.blocks[s];
                if (blocks == null) continue;
                for (int i = 0; i < 4096; i++) {
                    int x = cx + (i & 15), y = s * 16 + (i >> 8), z = cz + (i >> 4 & 15);
                    char code = blocks[i];
                    boolean deep = y <= deepest, full = full(code);
                    if (deep && !full && open(x0 + x, y, z0 + z)) dark(x, y, z);
                    if (code == 0 || (LandModels.of(code) & LandModels.DRAWN) == 0 || (deep || full) && !seen(x0 + x, y, z0 + z, deep)) continue;
                    if (listed == list.length) list = Arrays.copyOf(list, listed * 2);
                    list[listed++] = x | z << 5 | y << 10;
                }
            }
        }
        dark = used[0];
    }

    /** Where the last light of a cave's mouth ends nothing more is looked at. Whoever looks in sees the dark there, and not the sky behind the land. */
    private void dark(int x, int y, int z) {
        for (int i = 0; i < 6; i++) {
            int bx = x0 + x + DX[i], by = y + DY[i], bz = z0 + z + DZ[i];
            if (full(block(bx, by, bz)) || open(bx, by, bz)) continue;
            float ax = DX[i] > 0 ? 1 : 0, ay = DY[i] > 0 ? 1 : 0, az = DZ[i] > 0 ? 1 : 0;
            int[] to = room(0, 4);
            for (int n = 0; n < 4; n++) {
                int k = DX[i] + DY[i] + DZ[i] > 0 ? 3 - n : n, u = k == 1 || k == 2 ? 1 : 0, v = k >> 1, p = used[0] + n * WORDS;
                to[p] = Float.floatToRawIntBits(x + (DX[i] != 0 ? ax : u));
                to[p + 1] = Float.floatToRawIntBits(y + (DY[i] != 0 ? ay : DX[i] != 0 ? u : v));
                to[p + 2] = Float.floatToRawIntBits(z + (DZ[i] != 0 ? az : v));
                to[p + 3] = 0xFF080606;
                to[p + 4] = Float.floatToRawIntBits(plain[0]);
                to[p + 5] = Float.floatToRawIntBits(plain[1]);
                to[p + 6] = 0;
                to[p + 7] = LandKind.STONE | (i ^ 1) << 16;
            }
            used[0] += 4 * WORDS;
        }
    }

    /** Lets the game make the models, until this time. True: all of them are there. */
    boolean models(LandModels models, long until) {
        if (done == listed) return true;
        models.begin(this, x0, z0);
        try {
            while (done < listed) {
                int e = list[done++], x = x0 + (e & 31), y = e >> 10, z = z0 + (e >> 5 & 31);
                char code = block(x, y, z);
                int is = LandModels.of(code), part = (is & LandModels.CLEAR) != 0 ? 1 : 0;
                int n = models.block(x, y, z, code, part);
                while (faces[part] + n > kinds[part].length) kinds[part] = Arrays.copyOf(kinds[part], kinds[part].length * 2);
                Arrays.fill(kinds[part], faces[part], faces[part] + n, (byte) (is >> 8));
                faces[part] += n;
                if ((done & 15) != 0) continue;
                if (System.nanoTime() > until) break;
                if (!models.full()) continue;
                models.end();
                models.begin(this, x0, z0);
            }
            models.end();
        } catch (RuntimeException | Error failure) {
            models.stop();
            throw failure;
        }
        return done == listed;
    }

    /** Room for so many more corners. */
    int[] room(int part, int corners) {
        int need = used[part] + corners * WORDS;
        if (need > data[part].length) data[part] = Arrays.copyOf(data[part], Math.max(need, data[part].length * 2));
        return data[part];
    }

    int used(int part) {
        return used[part];
    }

    void add(int part, int corners) {
        used[part] += corners * WORDS;
    }

    /** Writes down what every face is of and where it looks to. */
    Made finish() {
        for (int part = 0; part < 2; part++) {
            int[] d = data[part];
            int from = part == 0 ? dark : 0;
            for (int p = from, face = 0; p < used[part]; p += 4 * WORDS, face++) {
                int is = kinds[part][face] & 255 | side(d, p) << 16;
                for (int k = 0; k < 4; k++) d[p + k * WORDS + 7] = is;
            }
        }
        return new Made(key, data, used);
    }

    /** Down, up, north, south, west, east. */
    private static int side(int[] d, int p) {
        float x = f(d, p), y = f(d, p + 1), z = f(d, p + 2), ax = f(d, p + WORDS) - x, ay = f(d, p + WORDS + 1) - y, az = f(d, p + WORDS + 2) - z;
        float bx = f(d, p + 2 * WORDS) - x, by = f(d, p + 2 * WORDS + 1) - y, bz = f(d, p + 2 * WORDS + 2) - z;
        float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx, h = Math.abs(nx), v = Math.abs(ny), w = Math.abs(nz);
        return v >= h && v >= w ? ny > 0 ? 1 : 0 : w >= h ? nz < 0 ? 2 : 3 : nx < 0 ? 4 : 5;
    }

    private static float f(int[] d, int i) {
        return Float.intBitsToFloat(d[i]);
    }
}
