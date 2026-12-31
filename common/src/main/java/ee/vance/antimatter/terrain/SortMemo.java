package ee.vance.antimatter.terrain;

import org.joml.Vector3f;

/**
 * One translucent quad order of a section and the camera it was sorted for, plus a radius around that camera inside
 * which vanilla's sort provably returns the same order.
 *
 * <p>Vanilla's order is the stable sort by float key K_i = |c - p_i|^2 (JOML distanceSquared), farthest first: the
 * unique permutation in which every neighbour pair (a, b) has K_a &gt; K_b, or K_a == K_b and a &lt; b. So an order
 * stays vanilla's exactly as long as every neighbour pair keeps that relation, and two exact tests follow:
 * <ul>
 * <li>{@link #stillSorted}: given the new keys, check every neighbour pair (O(n), no rounding argument at all).</li>
 * <li>{@link #covers}: no keys needed. With exact squared distances D, D_a - D_b is linear in the camera
 * (gradient 2 (p_b - p_a)), so it can only change sign where the camera crosses the plane halfway between p_a and p_b.
 * The float key differs from D by at most {@link #REL} D (three roundings of a subtraction, a square, two additions:
 * under 6 units of 2^-24, with or without fma). A pair is safe while D_a - D_b stays above REL (D_a + D_b): then
 * K_a &gt; K_b strictly. {@link #of} takes, for every neighbour pair, the camera distance at which that could first
 * fail, and keeps the smallest. Pairs with bit-identical centroids always tie and keep their index order. A pair that
 * ties or nearly ties now gives radius 0 (no reuse). A second, per-axis form of the same bound also holds:
 * 2 |dc . v| &lt;= sum_k 2 |dc_k| |v_k|, so with w_k = max over pairs of 2 |v_k| / slack, any move with
 * sum_k |dc_k| w_k &lt; 1 keeps every pair (a flat water surface has v_y = 0: vertical moves never reorder it).
 * A camera is covered when either form holds and it stays within {@link #R_MAX}.</li>
 * </ul>
 */
public final class SortMemo {
    /** Bound on |K - D| / D for one float key (6 roundings need 6.0000004 u; 8 u leaves room), plus double slack. */
    static final double REL = 8 * 0x1p-24 + 1e-12;
    /** Radius cap in blocks: the error term is bounded with this much movement. */
    static final double R_MAX = 16;

    /** The centroid array of the mesh this order belongs to (identity marks the mesh). */
    public final Vector3f[] centroids;
    public final int[] order;
    public final float cx, cy, cz;
    /** Squared radius in blocks, already shrunk by a relative margin; 0 = valid only at the camera itself. */
    public final double r2;
    /** Per-axis weights of the second form, negative = that form is off (some pair ties). */
    final double wx, wy, wz;

    SortMemo(Vector3f[] centroids, int[] order, float cx, float cy, float cz, double r, double wx, double wy, double wz) {
        this.centroids = centroids;
        this.order = order;
        this.cx = cx;
        this.cy = cy;
        this.cz = cz;
        double rr = r * (1 - 1e-9);
        this.r2 = rr > 0 ? rr * rr : 0;
        this.wx = wx;
        this.wy = wy;
        this.wz = wz;
    }

    /** True when vanilla's sort for camera (x, y, z) (section-relative floats) is exactly {@link #order}. */
    public boolean covers(float x, float y, float z) {
        double dx = (double) x - cx;
        double dy = (double) y - cy;
        double dz = (double) z - cz;
        double d2 = dx * dx + dy * dy + dz * dz;
        if (d2 == 0 || d2 < r2) {
            return true;
        }
        return wx >= 0 && d2 < R_MAX * R_MAX * (1 - 1e-9)
                && Math.abs(dx) * wx + Math.abs(dy) * wy + Math.abs(dz) * wz < 1 - 1e-9;
    }

    /** True when {@code order} is the stable descending order of {@code keys} (vanilla's comparator on these keys). */
    static boolean stillSorted(int[] order, float[] keys) {
        for (int k = 0, n = order.length - 1; k < n; k++) {
            int a = order[k];
            int b = order[k + 1];
            float ka = keys[a];
            float kb = keys[b];
            if (!(ka > kb || (ka == kb && a < b))) {
                return false;
            }
        }
        return true;
    }

    /** Builds the memo of {@code order}, which must be vanilla's order for camera (x, y, z). */
    static SortMemo of(Vector3f[] c, int[] order, float x, float y, float z) {
        double r = R_MAX;
        double wx = 0, wy = 0, wz = 0;
        int n = order.length;
        double next = n > 0 ? dist2(c[order[0]], x, y, z) : 0;
        for (int k = 0; k < n - 1; k++) {
            Vector3f pa = c[order[k]];
            Vector3f pb = c[order[k + 1]];
            double da = next;
            double db = dist2(pb, x, y, z);
            next = db;
            double vx = (double) pb.x - pa.x;
            double vy = (double) pb.y - pa.y;
            double vz = (double) pb.z - pa.z;
            if (pa.x == pb.x && pa.y == pb.y && pa.z == pb.z) {
                continue; // same inputs, same key at every camera: the index order between them never changes
            }
            double v = Math.sqrt(vx * vx + vy * vy + vz * vz) * (1 + 1e-12);
            double a = Math.sqrt(da) + R_MAX;
            double b = Math.sqrt(db) + R_MAX;
            double margin = REL * (a * a + b * b) * (1 + 1e-12) + 1e-13 * (da + db);
            double gap = da - db - margin;
            if (!(gap > 0)) {
                r = 0;
                wx = -1;
                break;
            }
            r = Math.min(r, gap / (2 * v));
            double f = 2 * (1 + 1e-12) / gap;
            wx = Math.max(wx, Math.abs(vx) * f);
            wy = Math.max(wy, Math.abs(vy) * f);
            wz = Math.max(wz, Math.abs(vz) * f);
        }
        return new SortMemo(c, order, x, y, z, r, wx, wy, wz);
    }

    private static double dist2(Vector3f p, float x, float y, float z) {
        double dx = (double) x - p.x;
        double dy = (double) y - p.y;
        double dz = (double) z - p.z;
        return dx * dx + dy * dy + dz * dz;
    }
}
