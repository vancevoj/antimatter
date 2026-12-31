package ee.vance.antimatter.terrain;

import org.joml.Matrix4fc;
import org.joml.Vector4f;

/**
 * The terrain graph admits whole sections against a padded view. During travel, a layer
 * in an admitted section can be entirely outside the real view. Recheck its existing
 * vertex bounds against four side planes, without reading depth or issuing more draws.
 */
final class FlightClip {
    private static final double MOVE = 0.75;
    private static final double TURN = 0.006;
    private static final double BOB = 0.125;
    private final Vector4f[] planes = {new Vector4f(), new Vector4f(), new Vector4f(), new Vector4f()};
    private final Vector4f next = new Vector4f();
    private double x, y, z;
    private int layers;
    private int[] cuts = new int[1024];
    private long passes, checked, removed, grouped;

    /** Changes to a mesh or to its place in the gathered list always force a new pass. */
    boolean update(int allowed, Matrix4fc matrix, double cx, double cy, double cz, boolean rebuild,
                   int count, SectionData[] data, int[] masks, int[] ox, int[] oy, int[] oz) {
        if (allowed == 0 || !EarlyDepth.perspective(matrix)) {
            boolean restore = layers != 0;
            layers = 0;
            return restore;
        }
        if (!rebuild && layers == allowed && reusable(matrix, cx, cy, cz)) return false;
        boolean changed = layers != allowed;
        layers = allowed;
        x = cx;
        y = cy;
        z = cz;
        for (int i = 0; i < 4; i++) {
            if (!matrix.frustumPlane(i, planes[i]).isFinite()) {
                layers = 0;
                return true;
            }
        }
        if (count > cuts.length) cuts = new int[count * 2];
        passes++;
        for (int i = 0; i < count; i++) {
            int live = masks[i] & allowed;
            checked += Integer.bitCount(live);
            double dx = ox[i] - cx, dy = oy[i] - cy, dz = oz[i] - cz;
            int mask = 0;
            // Solid, plants and water often occupy one section. Classify the cached
            // union once, then test each layer only against sides crossing the union.
            int edges = 15;
            if ((live & (live - 1)) != 0) {
                edges = classify(data[i].unionBounds(), dx, dy, dz, 15, true);
                if (edges <= 0) grouped++;
            }
            if (edges < 0) {
                mask = live;
            } else if (edges > 0) {
                for (int m = live; m != 0; m &= m - 1) {
                    int l = Integer.numberOfTrailingZeros(m);
                    if (classify(data[i].bounds[l], dx, dy, dz, edges, false) < 0) mask |= 1 << l;
                }
            }
            removed += Integer.bitCount(mask);
            changed |= cuts[i] != mask;
            cuts[i] = mask;
        }
        return changed;
    }

    private boolean reusable(Matrix4fc m, double cx, double cy, double cz) {
        if (Math.abs(cx - x) + Math.abs(cy - y) + Math.abs(cz - z) > MOVE) return false;
        for (int i = 0; i < 4; i++) {
            Vector4f p = m.frustumPlane(i, next);
            Vector4f old = planes[i];
            if (!(Math.abs((double)p.x - old.x) + Math.abs((double)p.y - old.y)
                    + Math.abs((double)p.z - old.z) <= TURN && Math.abs((double)p.w - old.w) <= BOB)) return false;
        }
        return true;
    }

    /** -1 outside, otherwise the sides needing finer checks. Unknown boxes give no proof. */
    private int classify(float[] b, double dx, double dy, double dz, int sides, boolean group) {
        if (b == null) return sides;
        double x0 = dx + b[0], y0 = dy + b[1], z0 = dz + b[2];
        double x1 = dx + b[3], y1 = dy + b[4], z1 = dz + b[5];
        if (!(x0 <= x1 && y0 <= y1 && z0 <= z1)) return sides;
        // For any vertex the change in signed plane distance is bounded by camera
        // L1 motion, change of plane constant and normal L1 drift times max coordinate.
        double far = Math.max(Math.max(Math.abs(x0), Math.abs(x1)), Math.max(Math.max(Math.abs(y0), Math.abs(y1)),
                Math.max(Math.abs(z0), Math.abs(z1))));
        double margin = MOVE + BOB + 0.0625 + (TURN + 0.0001) * far;
        int edges = 0;
        for (int m = sides; m != 0; m &= m - 1) {
            int side = Integer.numberOfTrailingZeros(m);
            Vector4f p = planes[side];
            double max = p.x * (p.x >= 0 ? x1 : x0) + p.y * (p.y >= 0 ? y1 : y0)
                    + p.z * (p.z >= 0 ? z1 : z0) + p.w;
            if (max < -margin) return -1;
            if (group) {
                double min = p.x * (p.x >= 0 ? x0 : x1) + p.y * (p.y >= 0 ? y0 : y1)
                        + p.z * (p.z >= 0 ? z0 : z1) + p.w;
                if (min < 0) edges |= 1 << side;
            }
        }
        return edges;
    }

    boolean hidden(int i, int layer) {
        return layers != 0 && (cuts[i] & (1 << layer)) != 0;
    }

    boolean uses(int layer) {
        return (layers & (1 << layer)) != 0;
    }

    String report() {
        return ", flight clip " + removed + "/" + checked + " layer bounds outside in " + passes + " passes, "
                + grouped + " sections checked as one";
    }
}
