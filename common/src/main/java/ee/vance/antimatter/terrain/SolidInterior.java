package ee.vance.antimatter.terrain;

import org.lwjgl.system.MemoryUtil;

import java.util.Arrays;

/**
 * Solid meshes sometimes contain whole cubes with both faces of a shared wall
 * (notably opaque leaves). Keep those vertices for close views and nonstandard
 * shaders. Mark their indices once, while the worker still has the original mesh.
 */
final class SolidInterior {
    // Use the complete mesh near the player. The depth precision of touching
    // faces can otherwise change a row of pixels when looking down a grid line.
    private static final int PAD = 24;
    static final int SHIFT = 8;
    static final int MASK = 0x7e << SHIFT;
    // Bits 15..26 are exterior faces split by distance along their normal.
    // Keep the original six directions for ambiguous geometry and near planes.
    static final int MID = 14, FAR = 20;
    static final int SLICES = (0x7e << MID) | (0x7e << FAR);
    private static final ThreadLocal<SolidInterior> LOCAL = ThreadLocal.withInitial(SolidInterior::new);
    private static final int[] STEP = {0, -256, 256, -16, 16, -1, 1};
    private final byte[] walls = new byte[4096];
    private final short[] front = new short[CompactIndices.MAX_QUADS];

    private SolidInterior() {}

    static int mark(long src, byte[] bins, int present) {
        if (bins.length > CompactIndices.MAX_QUADS || (present & 0x7e) != 0x7e) return present;
        return LOCAL.get().classify(src, bins, present);
    }

    private int classify(long src, byte[] bins, int present) {
        Arrays.fill(walls, (byte) 0);
        for (int q = 0; q < bins.length; q++) {
            int b = bins[q];
            int cell = b == 0 ? -1 : owner(src + 128L * q, b);
            if (cell >= 0) {
                walls[cell] |= (byte) (1 << b);
                int axis = b <= 2 ? 8 : b <= 4 ? 4 : 0;
                int coord = (cell >> axis) & 15;
                // Never depend on the mesh, loading status or visibility of another section.
                cell = coord == ((b & 1) == 0 ? 15 : 0) ? -2 : cell + STEP[b];
            }
            front[q] = (short) cell;
        }
        int kept = 0;
        for (int q = 0; q < bins.length; q++) {
            int b = bins[q];
            if (front[q] >= 0 && walls[front[q]] == 0x7e) {
                b += SHIFT;
            } else if (front[q] == -2) {
                // A full outward face on plane 0 or 16. No neighbour lookup.
                b += FAR;
            } else if (front[q] >= 0) {
                // The neighbour index gives us the plane without rereading a vertex.
                int coord = (front[q] >> (b <= 2 ? 8 : b <= 4 ? 4 : 0)) & 15;
                int fromBack = (b & 1) == 0 ? coord : 15 - coord;
                b += fromBack >= 11 ? FAR : fromBack >= 5 ? MID : 0;
            }
            bins[q] = (byte) b;
            kept |= 1 << b;
        }
        return kept;
    }

    /** Input already has a known plane and winding. Require a complete grid square,
     * with opposite corners 0,2 and both other corners on its perimeter. */
    private static int owner(long p, int b) {
        int axis = b <= 2 ? 4 : b <= 4 ? 8 : 0;
        int u = axis == 0 ? 4 : 0;
        int v = axis == 8 ? 4 : 8;
        float plane = MemoryUtil.memGetFloat(p + axis);
        float u0 = MemoryUtil.memGetFloat(p + u), v0 = MemoryUtil.memGetFloat(p + v);
        float u2 = MemoryUtil.memGetFloat(p + 64 + u), v2 = MemoryUtil.memGetFloat(p + 64 + v);
        if (plane != (int) plane || u0 != (int) u0 || v0 != (int) v0
                || u2 != (int) u2 || v2 != (int) v2
                || Math.abs(u2 - u0) != 1 || Math.abs(v2 - v0) != 1) return -1;
        float u1 = MemoryUtil.memGetFloat(p + 32 + u), v1 = MemoryUtil.memGetFloat(p + 32 + v);
        float u3 = MemoryUtil.memGetFloat(p + 96 + u), v3 = MemoryUtil.memGetFloat(p + 96 + v);
        if (!(u1 == u0 && v1 == v2 && u3 == u2 && v3 == v0
                || u1 == u2 && v1 == v0 && u3 == u0 && v3 == v2)) return -1;
        int a = (int) plane - ((b & 1) == 0 ? 1 : 0);
        int i = (int) Math.min(u0, u2), j = (int) Math.min(v0, v2);
        if (((a | i | j) & ~15) != 0) return -1;
        return axis == 4 ? (a << 8 | j << 4 | i)
                : axis == 8 ? (j << 8 | a << 4 | i) : (i << 8 | j << 4 | a);
    }

    /** The extra bins keep their original direction. Even the near fallback still culls back faces. */
    static int visible(int vis, boolean enabled, double x, double y, double z) {
        if (enabled && (x < -PAD || x > 16 + PAD || y < -PAD || y > 16 + PAD || z < -PAD || z > 16 + PAD)) return vis;
        return vis | ((vis & 0x7e) << SHIFT);
    }

    static int slices(int vis, boolean enabled, double x, double y, double z, double margin) {
        int directions = vis & 0x7e;
        if (!enabled) return vis | directions << MID | directions << FAR;
        int middle = pair(y, margin, 5) | pair(z, margin, 5) << 2 | pair(x, margin, 5) << 4;
        int far = pair(y, margin, 11) | pair(z, margin, 11) << 2 | pair(x, margin, 11) << 4;
        return vis | (directions & middle) << MID | (directions & far) << FAR;
    }

    private static int pair(double eye, double margin, int depth) {
        return (eye < 16 - depth + margin ? 2 : 0) | (eye > depth - margin ? 4 : 0);
    }

    static void widen(float[] b) {
        for (int i = 0; i < 6; i += 2) {
            b[i] = Math.min(b[i], -PAD);
            b[i + 1] = Math.max(b[i + 1], 16 + PAD);
        }
    }

    static void widenSlices(float[] bounds, int present) {
        // The fallback for closed cubes reaches 24 blocks outside the section.
        // Ordinary plane decisions only cross 5 or 11 on the affected axis.
        int axes = (present >>> MID | present >>> FAR) & 0x7e;
        for (int i = 0; i < 6; i += 2) {
            if ((axes & (6 << i)) == 0) continue;
            bounds[i] = Math.min(bounds[i], 5);
            bounds[i + 1] = Math.max(bounds[i + 1], 11);
        }
    }
}
