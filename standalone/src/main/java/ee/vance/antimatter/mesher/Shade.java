package ee.vance.antimatter.mesher;

/**
 * Smooth lighting of one face, with the game's numbers and in the game's order of sums, out of the arrays of a {@link Region}.
 * Sides are numbered D U N S W E everywhere.
 */
final class Shade {
    // the four neighbours of a side the corners are made of, as steps in the region's arrays
    private static final int D = Region.AROUND[0], U = Region.AROUND[1], N = Region.AROUND[2], S = Region.AROUND[3], W = Region.AROUND[4], E = Region.AROUND[5];
    private static final int[][] CORNERS = {{W, E, N, S}, {E, W, N, S}, {U, D, E, W}, {W, E, D, U}, {U, D, N, S}, {D, U, N, S}};
    /** Which vertex of the face gets corner 0, 1, 2, 3. */
    private static final int[][] ORDER = {{0, 1, 2, 3}, {2, 3, 0, 1}, {3, 0, 1, 2}, {0, 1, 2, 3}, {3, 0, 1, 2}, {1, 2, 3, 0}};
    // how much of each corner a vertex takes when the face is smaller than the block: pairs of edges, 6 and up are "one minus"
    private static final int FD = 6, FU = 7, FN = 8, FS = 9, FW = 10, FE = 11, d = 0, u = 1, n = 2, s = 3, w = 4, e = 5;
    private static final int[][][] WEIGHTS = {
            null, null, // 1.8.9 never interpolates the top or bottom of a block
            {{u, FW, u, w, FU, w, FU, FW}, {u, FE, u, e, FU, e, FU, FE}, {d, FE, d, e, FD, e, FD, FE}, {d, FW, d, w, FD, w, FD, FW}},
            {{u, FW, FU, FW, FU, w, u, w}, {d, FW, FD, FW, FD, w, d, w}, {d, FE, FD, FE, FD, e, d, e}, {u, FE, FU, FE, FU, e, u, e}},
            {{u, s, u, FS, FU, FS, FU, s}, {u, n, u, FN, FU, FN, FU, n}, {d, n, d, FN, FD, FN, FD, n}, {d, s, d, FS, FD, FS, FD, s}},
            {{FD, s, FD, FS, d, FS, d, s}, {FD, n, FD, FN, d, FN, d, n}, {FU, n, FU, FN, u, FN, u, n}, {FU, s, FU, FS, u, FS, u, s}}};

    final float[] color = new float[4];
    final int[] light = new int[4];
    /** Edges of the face in D U N S W E, then one minus each. */
    final float[] shape = new float[12];

    /** i: the block; out: the face lies on the outside of the block; part: it does not cover the whole side. */
    void face(Region r, int i, int side, boolean out, boolean part) {
        int ahead = Region.AROUND[side], c = out ? i + ahead : i;
        int[] k = CORNERS[side];
        int a0 = c + k[0], a1 = c + k[1], a2 = c + k[2], a3 = c + k[3];
        Region.Traits[] t = r.traits;
        int l0 = lit(r, a0), l1 = lit(r, a1), l2 = lit(r, a2), l3 = lit(r, a3);
        float s0 = t[a0].shade, s1 = t[a1].shade, s2 = t[a2].shade, s3 = t[a3].shade;
        boolean c0 = t[a0 + ahead].clear, c1 = t[a1 + ahead].clear, c2 = t[a2 + ahead].clear, c3 = t[a3 + ahead].clear;
        float s02, s03, s12, s13;
        int l02, l03, l12, l13;
        if (c2 || c0) { s02 = t[a0 + k[2]].shade; l02 = lit(r, a0 + k[2]); } else { s02 = s0; l02 = l0; }
        if (c3 || c0) { s03 = t[a0 + k[3]].shade; l03 = lit(r, a0 + k[3]); } else { s03 = s0; l03 = l0; }
        if (c2 || c1) { s12 = t[a1 + k[2]].shade; l12 = lit(r, a1 + k[2]); } else { s12 = s1; l12 = l1; }
        if (c3 || c1) { s13 = t[a1 + k[3]].shade; l13 = lit(r, a1 + k[3]); } else { s13 = s1; l13 = l1; }
        int own = lit(r, i);
        if (out || !t[i + ahead].opaque) own = lit(r, i + ahead);
        float mid = t[out ? c : i].shade;
        float f0 = (s3 + s0 + s03 + mid) * .25f, f1 = (s2 + s0 + s02 + mid) * .25f, f2 = (s2 + s1 + s12 + mid) * .25f, f3 = (s3 + s1 + s13 + mid) * .25f;
        int b0 = mix(l3, l0, l03, own), b1 = mix(l2, l0, l02, own), b2 = mix(l2, l1, l12, own), b3 = mix(l3, l1, l13, own);
        int[] o = ORDER[side];
        if (part && side >= 2) {
            float[] q = shape;
            for (int v = 0; v < 4; v++) {
                int[] g = WEIGHTS[side][v];
                float w0 = q[g[0]] * q[g[1]], w1 = q[g[2]] * q[g[3]], w2 = q[g[4]] * q[g[5]], w3 = q[g[6]] * q[g[7]];
                color[o[v]] = f0 * w0 + f1 * w1 + f2 * w2 + f3 * w3;
                int hi = (int) ((b0 >> 16 & 255) * w0 + (b1 >> 16 & 255) * w1 + (b2 >> 16 & 255) * w2 + (b3 >> 16 & 255) * w3) & 255;
                int lo = (int) ((b0 & 255) * w0 + (b1 & 255) * w1 + (b2 & 255) * w2 + (b3 & 255) * w3) & 255;
                light[o[v]] = hi << 16 | lo;
            }
        } else {
            light[o[0]] = b0;
            light[o[1]] = b1;
            light[o[2]] = b2;
            light[o[3]] = b3;
            color[o[0]] = f0;
            color[o[1]] = f1;
            color[o[2]] = f2;
            color[o[3]] = f3;
        }
    }

    /** In this version the block at the sample position supplies both glow and the slab rule. */
    static int lit(Region r, int i) {
        int l = r.light(i, r.traits[i].glow);
        if (l != 0 || !r.traits[i].slab) return l;
        i -= Region.LAYER;
        return r.light(i, r.traits[i].glow);
    }

    private static int mix(int a, int b, int c, int own) {
        if (a == 0) a = own;
        if (b == 0) b = own;
        if (c == 0) c = own;
        return a + b + c + own >> 2 & 0xFF00FF;
    }
}
