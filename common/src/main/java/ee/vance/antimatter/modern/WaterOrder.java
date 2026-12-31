package ee.vance.antimatter.modern;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.renderpearl.api.pipeline.IndexType;
import ee.vance.antimatter.fx.RadixSort;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.util.Arrays;

/**
 * The order of the faces of water and glass in a section, farthest first, the same as the game's: a stable sort by the
 * squared distance of each face's middle. The last order is kept: a camera that moved a little mostly finds it still
 * right, which one look over neighbours in the order proves, and near where it was made not even that look is needed.
 */
public final class WaterOrder implements VertexSorting {
    private static final int BIG = 768;
    private static final ThreadLocal<float[][]> KEYS = ThreadLocal.withInitial(() -> new float[1][2048]);

    private final Vector3f eye;

    public WaterOrder(float x, float y, float z) {
        eye = new Vector3f(x, y, z);
    }

    /** As RenderSection.createVertexSorting, for the same camera. */
    public static WaterOrder at(SectionPos s, Vec3 camera) {
        return new WaterOrder((float) (camera.x - s.minBlockX()), (float) (camera.y - s.minBlockY()), (float) (camera.z - s.minBlockZ()));
    }

    /**
     * An order and where it was made. Two faces next to each other in the order change places only when the camera
     * crosses the plane halfway between them, so there is a distance the camera can move before the first pair can. The
     * bounds are those of {@code terrain/SortMemo} (float rounding included); pairs that tie leave no room. They are
     * worked out only when a second look found the order unchanged: most sections are sorted once in their life, and
     * where one step changed the order the next one will.
     */
    public static final class Memo {
        private static final double REL = 8 * 0x1p-24 + 1e-12, FAR = 16;
        final int[] order;
        private final float x, y, z;
        private double r2, wx, wy, wz;

        /** Knows the order, and of places only the one it was made at. */
        Memo(int[] order, float x, float y, float z) {
            this.order = order;
            this.x = x;
            this.y = y;
            this.z = z;
            wx = -1;
        }

        Memo(float[] c, int[] order, float x, float y, float z) {
            this(order, x, y, z);
            wx = 0;
            double r = FAR, next = order.length == 0 ? 0 : distance(c, order[0] * 3);
            for (int k = 0; k < order.length - 1; k++) {
                int a = order[k] * 3, b = order[k + 1] * 3;
                double da = next, db = next = distance(c, b), vx = (double) c[b] - c[a], vy = (double) c[b + 1] - c[a + 1], vz = (double) c[b + 2] - c[a + 2];
                if (c[a] == c[b] && c[a + 1] == c[b + 1] && c[a + 2] == c[b + 2]) continue;
                double v = Math.sqrt(vx * vx + vy * vy + vz * vz) * (1 + 1e-12), fa = Math.sqrt(da) + FAR, fb = Math.sqrt(db) + FAR;
                double gap = da - db - REL * (fa * fa + fb * fb) * (1 + 1e-12) - 1e-13 * (da + db);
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
            r *= 1 - 1e-9;
            r2 = r * r;
        }

        private double distance(float[] c, int at) {
            double dx = (double) x - c[at], dy = (double) y - c[at + 1], dz = (double) z - c[at + 2];
            return dx * dx + dy * dy + dz * dz;
        }

        boolean covers(WaterOrder o) {
            double dx = (double) o.eye.x - x, dy = (double) o.eye.y - y, dz = (double) o.eye.z - z, d2 = dx * dx + dy * dy + dz * dz;
            return d2 == 0 || d2 < r2 || wx >= 0 && d2 < FAR * FAR * (1 - 1e-9) && Math.abs(dx) * wx + Math.abs(dy) * wy + Math.abs(dz) * wz < 1 - 1e-9;
        }
    }

    /** From here the section's order is the one it has, without looking at a single face. */
    public boolean covered(MeshData.SortState s) {
        Memo m;
        synchronized (s) {
            m = s.antimatter$order;
        }
        if (m == null || !m.covers(this)) return false;
        return true;
    }

    /** From here the section's order is the one the graphics card has. */
    public boolean still(MeshData.SortState s, Turn turn) {
        Memo m = turn.card;
        if (m == null || !sorted(m.order, s.centroids().contents)) return false;
        synchronized (s) {
            if (s.antimatter$turns != turn.number || s.antimatter$running != 1) return false;
        }
        turn.card = new Memo(s.centroids().contents, m.order, eye.x, eye.y, eye.z);
        return true;
    }

    /**
     * One run of a section's sort task. The game lets two of them run at once and drops one after it sorted when the
     * section is built again, so an order counts as the graphics card's only when its run was alone from begin to end
     * and handed it over. Until then nobody skips anything; a run that never ends leaves it at that.
     */
    public static final class Turn {
        private final boolean aloneAtStart;
        private final int number;
        private final Memo made;
        private Memo card;

        private Turn(boolean aloneAtStart, int number, Memo made, Memo card) {
            this.aloneAtStart = aloneAtStart;
            this.number = number;
            this.made = made;
            this.card = card;
        }
    }

    public static Turn begin(MeshData.SortState s) {
        synchronized (s) {
            Turn t = new Turn(s.antimatter$running == 0, ++s.antimatter$turns, s.antimatter$made, s.antimatter$order);
            s.antimatter$running++;
            s.antimatter$order = null;
            return t;
        }
    }

    /** {@code sent}: the run ended well; an order it made is on its way to the graphics card. */
    public static void end(MeshData.SortState s, Turn t, boolean sent) {
        synchronized (s) {
            // The last to begin may also be the last to finish. Its upload can still have raced another.
            s.antimatter$running--;
            boolean alone = t.aloneAtStart && s.antimatter$running == 0 && s.antimatter$turns == t.number;
            s.antimatter$order = !alone ? null : s.antimatter$made == t.made ? t.card : sent ? s.antimatter$made : null;
        }
    }

    /** Switching to the game's sorter invalidates both the last computed order and the one submitted. */
    public static void forget(MeshData.SortState s) {
        synchronized (s) {
            s.antimatter$order = null;
            s.antimatter$made = null;
        }
    }

    private float[] keys(CompactVectorArray points) {
        float[] c = points.contents;
        int n = c.length / 3;
        float[][] mine = KEYS.get();
        if (mine[0].length < n) mine[0] = new float[n * 2];
        float[] keys = mine[0];
        for (int i = 0, at = 0; i < n; i++, at += 3) {
            float d = eye.distanceSquared(c[at], c[at + 1], c[at + 2]);
            if (!(d >= 0)) return null;
            keys[i] = d;
        }
        return keys;
    }

    /** One face after the other in the order: the first two that changed places end it. */
    private boolean sorted(int[] order, float[] c) {
        float last = Float.POSITIVE_INFINITY;
        for (int k = 0, before = -1; k < order.length; k++) {
            int f = order[k];
            float d = eye.distanceSquared(c[f * 3], c[f * 3 + 1], c[f * 3 + 2]);
            if (!(d >= 0) || !(last > d || last == d && before < f)) return false;
            last = d;
            before = f;
        }
        return true;
    }

    @Override
    public int[] sort(CompactVectorArray points) {
        return sort(points, null);
    }

    private int[] sort(CompactVectorArray points, Memo last) {
        int n = points.size();
        float[] keys = keys(points);
        if (keys == null) return VertexSorting.byDistance(eye).sort(points);
        int[] order = null;
        if (last != null && n < BIG && last.order.length == n) order = repair(last.order, keys);
        if (order == null) order = n >= BIG ? RadixSort.sortDescending(Arrays.copyOf(keys, n)) : small(keys, n);
        return order;
    }

    /** Distance and number in one long: plain sorting gives the game's order. Distances are never below zero. */
    private static int[] small(float[] keys, int n) {
        long[] k = new long[n];
        for (int i = 0; i < n; i++) k[i] = (long) ~Float.floatToRawIntBits(keys[i] + 0F) << 32 | i;
        Arrays.sort(k);
        int[] order = new int[n];
        for (int i = 0; i < n; i++) order[i] = (int) k[i];
        return order;
    }

    /** The last order with the few faces moved that changed places, or null: too many. */
    private static int[] repair(int[] last, float[] keys) {
        int[] order = last.clone();
        int left = 4 * order.length;
        for (int i = 1; i < order.length; i++) {
            int x = order[i], j = i - 1;
            float kx = keys[x];
            for (; j >= 0; j--) {
                int y = order[j];
                float ky = keys[y];
                if (!(kx > ky || kx == ky && x < y)) break;
                order[j + 1] = y;
                if (--left < 0) return null;
            }
            order[j + 1] = x;
        }
        return order;
    }

    // ------------------------------------------------------------------------------------------------ the list

    /** The sorted list as the game writes it, and behind it (water) the one without undersides. */
    public static ByteBufferBuilder.Result write(MeshData.SortState s, ByteBufferBuilder target, VertexSorting sorting) {
        int[] order;
        Memo memo = null;
        if (sorting instanceof WaterOrder o) {
            Memo last;
            synchronized (s) {
                last = s.antimatter$made;
            }
            order = o.sort(s.centroids(), last);
            memo = new Memo(order, o.eye.x, o.eye.y, o.eye.z);
        } else order = sorting.sort(s.centroids());
        Undersides u = s.antimatter$undersides;
        IndexType type = s.indexType();
        int n = order.length;
        long p = target.reserve((u == null ? n : n + n - u.count) * 6 * type.bytes);
        if (type == IndexType.SHORT) {
            for (int f : order) p = shorts(p, f * 4);
            if (u != null) for (int f : order) if (!u.down[f]) p = shorts(p, f * 4);
        } else {
            for (int f : order) p = ints(p, f * 4);
            if (u != null) for (int f : order) if (!u.down[f]) p = ints(p, f * 4);
        }
        ByteBufferBuilder.Result result = target.build();
        synchronized (s) {
            s.antimatter$made = memo;
            if (s.antimatter$running == 0) s.antimatter$order = memo; // the first one, it goes up together with its faces
        }
        return result;
    }

    /** Corners 0 1 2 2 3 0. */
    private static long shorts(long p, int v) {
        MemoryUtil.memPutLong(p, v * 0x0001000100010001L + 0x0002000200010000L);
        MemoryUtil.memPutInt(p + 8, v * 0x00010001 + 3);
        return p + 12;
    }

    private static long ints(long p, int v) {
        MemoryUtil.memPutLong(p, v | v + 1L << 32);
        MemoryUtil.memPutLong(p + 8, v + 2L | v + 2L << 32);
        MemoryUtil.memPutLong(p + 16, v + 3L | (long) v << 32);
        return p + 24;
    }
}
