package ee.vance.antimatter.mesher;

import ee.vance.antimatter.modern.FaceOrder;
import org.lwjgl.system.MemoryUtil;

/**
 * What is written once per different quad, ready to be copied: 128 bytes the way the graphics card reads them (four
 * corners, each x, y, z, u, v and 12 bytes only shader packs read), and behind them what the face lists need to know
 * about it.
 */
final class Records {
    static final int SIZE = 192, QUAD = 128, CORNER = 32;
    /** Behind the quad: distance along its side's normal, its box (6 floats), its side, the direction the game gives it. */
    static final int NEAR = 128, BOX = 132, SIDE = 156, DIRECTION = 160;

    /** The last 12 bytes of a corner are free, so shader packs may have them. NeoForge and Fabric API keep a colour there. */
    static final boolean FREE = false;

    private Records() {
    }

    static int side(long record) {
        return MemoryUtil.memGetInt(record + SIDE);
    }

    static void corner(long record, int corner, float x, float y, float z, long uv) {
        long p = record + (long) corner * CORNER;
        MemoryUtil.memPutFloat(p, x);
        MemoryUtil.memPutFloat(p + 4, y);
        MemoryUtil.memPutFloat(p + 8, z);
        MemoryUtil.memPutLong(p + 12, uv);
        MemoryUtil.memPutInt(p + 20, -1);
        MemoryUtil.memPutLong(p + 24, 0L);
    }

    /** Fills in what stands behind the quad. */
    static void finish(long record, int direction) {
        FaceOrder.describe(record, record + NEAR, record + BOX, record + SIDE);
        MemoryUtil.memPutInt(record + DIRECTION, direction);
    }

    /** Upper half of the last number of a corner in joined water faces (modern/WaterSheets.MARK): no other quad may look like one. */
    private static final int SHEET = 0x5A7E;

    /**
     * What shader packs ask of a quad, into the 12 free bytes of each corner: its normal and its tangent (a signed byte
     * each, the tangent with its handedness) and the middle of its texture. Bit for bit what the add-on's own patch
     * writes (vk/LandData.quad), which works on the same eight numbers per corner.
     */
    static void pack(long r) {
        float x0 = f(r), y0 = f(r + 4), z0 = f(r + 8), x1 = f(r + 32), y1 = f(r + 36), z1 = f(r + 40), x2 = f(r + 64), y2 = f(r + 68), z2 = f(r + 72), x3 = f(r + 96), y3 = f(r + 100), z3 = f(r + 104);
        float u0 = f(r + 12), v0 = f(r + 16), u1 = f(r + 44), v1 = f(r + 48), u2 = f(r + 76), v2 = f(r + 80), u3 = f(r + 108), v3 = f(r + 112);
        float ax = x2 - x0, ay = y2 - y0, az = z2 - z0, bx = x3 - x1, by = y3 - y1, bz = z3 - z1;
        float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx, nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (nl != 0) {
            nx /= nl;
            ny /= nl;
            nz /= nl;
        }
        float ex = x1 - x0, ey = y1 - y0, ez = z1 - z0;
        float du1 = u1 - u0, dv1 = v1 - v0, du2 = u2 - u0, dv2 = v2 - v0, det = du1 * dv2 - du2 * dv1, f = det == 0 ? 1 : 1 / det;
        float tx = f * (dv2 * ex - dv1 * ax), ty = f * (dv2 * ey - dv1 * ay), tz = f * (dv2 * ez - dv1 * az);
        float sx = f * (du1 * ax - du2 * ex), sy = f * (du1 * ay - du2 * ey), sz = f * (du1 * az - du2 * ez);
        float tl = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
        if (tl != 0) {
            tx /= tl;
            ty /= tl;
            tz /= tl;
        }
        float w = sx * (ty * nz - tz * ny) + sy * (tz * nx - tx * nz) + sz * (tx * ny - ty * nx) < 0 ? -1 : 1;
        int middle = Math.clamp(Math.round((u0 + u1 + u2 + u3) * 16384), 0, 65535) | Math.clamp(Math.round((v0 + v1 + v2 + v3) * 16384), 0, 65535) << 16;
        if (middle >>> 16 == SHEET) middle += 1 << 16;
        int normal = signed(nx) | signed(ny) << 8 | signed(nz) << 16, tangent = signed(tx) | signed(ty) << 8 | signed(tz) << 16 | signed(w) << 24;
        for (int i = 0; i < QUAD; i += CORNER) {
            MemoryUtil.memPutInt(r + i + 20, normal);
            MemoryUtil.memPutInt(r + i + 24, tangent);
            MemoryUtil.memPutInt(r + i + 28, middle);
        }
    }

    private static float f(long at) {
        return MemoryUtil.memGetFloat(at);
    }

    private static int signed(float v) {
        return Math.round(v * 127) & 255;
    }

    static boolean same(long a, long b) {
        if (MemoryUtil.memGetInt(a + DIRECTION) != MemoryUtil.memGetInt(b + DIRECTION)) return false;
        for (int i = 0; i < QUAD; i += CORNER) {
            if (MemoryUtil.memGetLong(a + i) != MemoryUtil.memGetLong(b + i) || MemoryUtil.memGetLong(a + i + 8) != MemoryUtil.memGetLong(b + i + 8)
                    || MemoryUtil.memGetLong(a + i + 16) != MemoryUtil.memGetLong(b + i + 16)) return false;
        }
        return true;
    }

    static int hash(long a) {
        long h = 0;
        for (int i = 0; i < QUAD; i += CORNER) {
            h = (h ^ MemoryUtil.memGetLong(a + i)) * 0x9E3779B97F4A7C15L;
            h = (h ^ h >>> 29 ^ MemoryUtil.memGetLong(a + i + 8)) * 0xBF58476D1CE4E5B9L;
            h ^= h >>> 32 ^ MemoryUtil.memGetInt(a + i + 16);
        }
        h *= 0x94D049BB133111EBL;
        return (int) (h >>> 32);
    }
}
