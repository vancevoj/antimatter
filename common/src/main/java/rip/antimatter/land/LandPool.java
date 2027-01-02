package rip.antimatter.land;

import java.util.Random;

/** A prediction of the exposed part of a vanilla lake. The same seeded ellipsoids can be
 * inspected as a height mask without visiting or modifying a world. Buried lakes stay buried. */
final class LandPool {
    final int x, z, level;
    final boolean lava;
    private final byte[] mask = new byte[256];

    private LandPool(int x, int z, int level, boolean lava) {
        this.x = x;
        this.z = z;
        this.level = level;
        this.lava = lava;
    }

    static LandPool predict(Random rng, LandSeed land, int x, int z, boolean lava) {
        // Feature origins are offset eight blocks from the selected centre.
        int a = x + rng.nextInt(16);
        int y = lava ? rng.nextInt(8 + rng.nextInt(248)) : rng.nextInt(256);
        int b = z + rng.nextInt(16);
        if (lava && y >= 63 && rng.nextInt(10) != 0) return null;
        long ground = land.surface(a, b);
        int surface = Math.min(y, LandColumn.top(ground) - 1);
        if (surface < 5) return null;
        LandPool pool = new LandPool(a, b, surface, lava);
        int n = 4 + rng.nextInt(4);
        for (int i = 0; i < n; i++) {
            double rx = 1.5 + 3 * rng.nextDouble(), ry = 1 + 2 * rng.nextDouble(), rz = 1.5 + 3 * rng.nextDouble();
            double cx = 1 + rx + (14 - 2 * rx) * rng.nextDouble();
            double cy = 2 + ry + (4 - 2 * ry) * rng.nextDouble();
            double cz = 1 + rz + (14 - 2 * rz) * rng.nextDouble();
            if (surface >= 50 && surface >= LandColumn.top(ground) - 9) pool.ellipse(cx, cy, cz, rx, ry, rz);
        }
        if (surface < 50 || surface < LandColumn.top(ground) - 9) return null;
        return pool.sealed(land) ? pool : null;
    }

    private static double sq(double v) { return v * v; }

    private void ellipse(double cx, double cy, double cz, double rx, double ry, double rz) {
        for (int b = Math.max(1, (int)(cz - rz)); b <= Math.min(14, (int)(cz + rz)); b++)
            for (int a = Math.max(1, (int)(cx - rx)); a <= Math.min(14, (int)(cx + rx)); a++) {
                double d = sq((a - cx) / rx) + sq((b - cz) / rz);
                if (d >= 1) continue;
                int column = 0;
                for (int h = 1; h <= 6; h++) if (d + sq((h - cy) / ry) < 1) column |= 1 << h;
                mask[a + b * 16] |= column;
            }
    }

    private boolean sealed(LandSeed land) {
        // A border below the waterline must be solid. Above it the lake cannot open into water.
        for (int i = 0; i < 256; i++) {
            int a = i & 15, b = i >> 4;
            int border = (mask[i] << 1 | mask[i] >> 1 | (a > 0 ? mask[i - 1] : 0)
                    | (a < 15 ? mask[i + 1] : 0) | (b > 0 ? mask[i - 16] : 0)
                    | (b < 15 ? mask[i + 16] : 0)) & ~mask[i];
            if (border == 0) continue;
            long c = land.surface(x + a, z + b);
            boolean wet = LandColumn.kind(c) == LandColumn.WATER;
            int top = LandColumn.top(c), floor = wet ? LandColumn.ground(c) : top;
            for (int bits = border; bits != 0; bits &= bits - 1) {
                int h = Integer.numberOfTrailingZeros(bits);
                int y = level + h - 4;
                if (h < 4) {
                    if (y >= (lava ? floor : top)) return false;
                } else if (wet && y >= floor && y < top) return false;
            }
        }
        return true;
    }

    void paint(int x0, int z0, long[] columns, boolean[] reserved, int water) {
        for (int b = Math.max(z0, z); b < Math.min(z + 16, z0 + 16); b++)
            for (int a = Math.max(x0, x); a < Math.min(x0 + 16, x + 16); a++) {
                int bits = mask[(b - z) * 16 + a - x];
                if (bits == 0) continue;
                int i = (b - z0) * 16 + a - x0;
                long c = columns[i];
                if (reserved[i] || LandColumn.kind(c) != LandColumn.GROUND || LandColumn.floating(c)) continue;
                int top = LandColumn.top(c);
                int ceiling = level - 4 + 32 - Integer.numberOfLeadingZeros(bits);
                if (ceiling < top) continue;
                int bed = level - 4 + Integer.numberOfTrailingZeros(bits);
                if (bed >= top) continue;
                if (bed < level) {
                    columns[i] = lava ? LandColumn.of(LandColumn.GROUND, level, level, 0xf57812, 15, false)
                            : LandColumn.water(level, bed, water, 0, LandPaint.bed(0x876043));
                } else {
                    columns[i] = lava ? LandColumn.of(LandColumn.GROUND, bed, bed, 0x827f7e, 0, false)
                            : LandColumn.at(c, bed);
                }
                reserved[i] = true;
            }
    }
}
