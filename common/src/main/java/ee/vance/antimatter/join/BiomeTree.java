package ee.vance.antimatter.join;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import net.minecraft.world.level.biome.Climate;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * join.biomeTree: the biome parameter search tree a world builds as its data packs load, built with less work in
 * vanilla's order.
 *
 * <p>Every world open builds the overworld's tree from about 7,600 biome parameter points ({@code Climate.RTree}) on the
 * thread that loads the data packs (0.2 s of the CPU lane's world open). At each level vanilla sorts the node list once
 * per axis with a chain of seven key comparators that recompute both nodes' midpoints on every comparison, cuts it into
 * buckets made as subtree objects (each box spanned one child at a time, a new parameter object per child and axis), and
 * keeps the axis whose boxes are narrowest. Here each node's midpoints are computed once, the sorts are the same stable
 * sort with the same chain in the same sequence, the buckets are priced on plain numbers, and only the winning axis's
 * buckets become subtrees; their order and every box, child and leaf are vanilla's (a test compares whole trees).
 */
public final class BiomeTree {
    private static volatile int state; // 0 unknown, 1 ours, -1 vanilla's

    private BiomeTree() {
    }

    private record Keyed(Object node, long[] keys) {
    }

    public static boolean usable() {
        if (!Feature.JOIN_BIOME_TREE.on()) {
            return false;
        }
        int s = state;
        if (s == 0) {
            String hit = ForeignPatches.text(ForeignPatches.hits("net/minecraft/world/level/biome/Climate$RTree",
                    Set.of("build", "sort", "comparator", "bucketize", "buildParameterSpace", "cost", "create")));
            if (hit == null) {
                hit = ForeignPatches.text(ForeignPatches.hits("net/minecraft/world/level/biome/Climate$RTree$SubTree", Set.of("<init>")));
            }
            s = hit == null ? 1 : -1;
            if (hit != null) {
                Guard.disable(Feature.JOIN_BIOME_TREE, "another mod changes the biome search tree build: " + hit);
            }
            state = s;
        }
        return s > 0;
    }

    /** The list's nodes in sorted order (tests call it with their own parameter reader). */
    static Object[] sorted(List<Object> children, int dims, int first, boolean absolute, Function<Object, Climate.Parameter[]> space) {
        int n = children.size();
        Keyed[] a = new Keyed[n];
        for (int i = 0; i < n; i++) {
            Object node = children.get(i);
            Climate.Parameter[] ps = space.apply(node);
            long[] keys = new long[dims];
            for (int d = 0; d < dims; d++) {
                Climate.Parameter p = ps[d];
                long m = (p.min() + p.max()) / 2L;
                keys[d] = absolute ? Math.abs(m) : m;
            }
            a[i] = new Keyed(node, keys);
        }
        // Arrays.sort on objects is the stable merge sort List.sort uses: equal keys keep their order
        Arrays.sort(a, (x, y) -> {
            long[] kx = x.keys;
            long[] ky = y.keys;
            for (int i = 0; i < dims; i++) {
                int d = first + i;
                if (d >= dims) {
                    d -= dims;
                }
                int c = Long.compare(kx[d], ky[d]);
                if (c != 0) {
                    return c;
                }
            }
            return 0;
        });
        Object[] r = new Object[n];
        for (int i = 0; i < n; i++) {
            r[i] = a[i].node;
        }
        return r;
    }

    private static final MethodHandle SUBTREE;
    private static final MethodHandle VANILLA_BUILD;

    static {
        MethodHandle sub = null;
        MethodHandle build = null;
        try {
            Class<?> rtree = Class.forName("net.minecraft.world.level.biome.Climate$RTree");
            Class<?> node = Class.forName("net.minecraft.world.level.biome.Climate$RTree$Node");
            Class<?> subtree = Class.forName("net.minecraft.world.level.biome.Climate$RTree$SubTree");
            MethodHandles.Lookup ls = MethodHandles.privateLookupIn(subtree, MethodHandles.lookup());
            sub = ls.findConstructor(subtree, MethodType.methodType(void.class, List.class)).asType(MethodType.methodType(Object.class, List.class));
            MethodHandles.Lookup lr = MethodHandles.privateLookupIn(rtree, MethodHandles.lookup());
            build = lr.findStatic(rtree, "build", MethodType.methodType(node, int.class, List.class, int.class)).asType(MethodType.methodType(Object.class, int.class, List.class, int.class));
        } catch (Throwable t) {
            ee.vance.antimatter.core.Log.warn("join.biomeTree: the search tree's classes are not reachable (" + t + "), vanilla builds it");
        }
        SUBTREE = sub;
        VANILLA_BUILD = build;
    }

    /**
     * RTree.build for more than six nodes: vanilla's steps on numbers. For each axis in turn the nodes are sorted by the
     * axis chain (in place, one sort after the other, as vanilla does), cut into buckets of vanilla's size and priced by
     * the buckets' summed box widths; the first cheapest axis wins, its buckets become subtrees, which are sorted by the
     * chain of absolute midpoints from that axis, and each bucket's nodes are built the same way in that order. Vanilla
     * makes a subtree object, with a new box object per child, for every bucket of every axis; here only the winning
     * axis's buckets become objects. Returns null when vanilla's own build must run.
     */
    public static Object build(int dims, List<?> children, Function<Object, Climate.Parameter[]> space) throws Throwable {
        if (SUBTREE == null || VANILLA_BUILD == null || dims != 7 || children.size() <= 19) {
            return null;
        }
        return buildBig(children.toArray(), space);
    }

    private static Object buildAny(Object[] nodes, Function<Object, Climate.Parameter[]> space) throws Throwable {
        if (nodes.length <= 19) {
            // vanilla: one node is itself; up to six are sorted by their summed absolute midpoints into one subtree
            return (Object) VANILLA_BUILD.invokeExact(7, (List<?>) Arrays.asList(nodes), 19);
        }
        return buildBig(nodes, space);
    }

    /** A node of one level: its index, its midpoints (the sort keys) and its box edges. */
    private static final class Item {
        final int index;
        final long[] keys = new long[7];
        final long[] lo = new long[7];
        final long[] hi = new long[7];

        Item(int index) {
            this.index = index;
        }
    }

    private static Object buildBig(Object[] nodes, Function<Object, Climate.Parameter[]> space) throws Throwable {
        int n = nodes.length;
        Item[] cur = new Item[n];
        for (int i = 0; i < n; i++) {
            Climate.Parameter[] ps = space.apply(nodes[i]);
            Item it = new Item(i);
            for (int d = 0; d < 7; d++) {
                Climate.Parameter p = ps[d];
                long lo = p.min();
                long hi = p.max();
                it.lo[d] = lo;
                it.hi[d] = hi;
                it.keys[d] = (lo + hi) / 2L;
            }
            cur[i] = it;
        }
        // vanilla's bucket size, the same expression
        int size = (int) Math.pow(19, Math.floor(Math.log(n - 0.01) / Math.log(19)));
        long best = Long.MAX_VALUE;
        Item[] bestOrder = null;
        int bestAxis = -1;
        for (int k = 0; k < 7; k++) {
            Arrays.sort(cur, CHAINS[k]);
            long l = price(cur, size);
            if (best > l) {
                best = l;
                bestAxis = k;
                bestOrder = cur.clone();
            }
        }
        // the winning axis's buckets, as subtrees (their boxes come from vanilla's constructor)
        int buckets = (n + size - 1) / size;
        Object[][] members = new Object[buckets][];
        List<Object> subtrees = new ArrayList<>(buckets);
        for (int b = 0; b < buckets; b++) {
            int from = b * size;
            int to = Math.min(n, from + size);
            Object[] m = new Object[to - from];
            for (int x = from; x < to; x++) {
                m[x - from] = nodes[bestOrder[x].index];
            }
            members[b] = m;
            subtrees.add((Object) SUBTREE.invokeExact((List<?>) new ArrayList<>(Arrays.asList(m))));
        }
        // sorted by the absolute midpoint chain from the winning axis; each keeps its own members
        Object[] order = sorted(subtrees, 7, bestAxis, true, space);
        java.util.IdentityHashMap<Object, Object[]> of = new java.util.IdentityHashMap<>(buckets * 2);
        for (int b = 0; b < buckets; b++) {
            of.put(subtrees.get(b), members[b]);
        }
        List<Object> built = new ArrayList<>(buckets);
        for (Object t : order) {
            built.add(buildAny(of.get(t), space));
        }
        return (Object) SUBTREE.invokeExact((List<?>) built);
    }

    /** Vanilla's price of one axis: the summed widths of the buckets' boxes, buckets of {@code size} in sorted order. */
    private static long price(Item[] cur, int size) {
        long l = 0L;
        long[] bmin = new long[7];
        long[] bmax = new long[7];
        int n = cur.length;
        for (int from = 0; from < n; from += size) {
            int to = Math.min(n, from + size);
            Item first = cur[from];
            System.arraycopy(first.lo, 0, bmin, 0, 7);
            System.arraycopy(first.hi, 0, bmax, 0, 7);
            for (int x = from + 1; x < to; x++) {
                long[] lo = cur[x].lo;
                long[] hi = cur[x].hi;
                for (int d = 0; d < 7; d++) {
                    if (lo[d] < bmin[d]) {
                        bmin[d] = lo[d];
                    }
                    if (hi[d] > bmax[d]) {
                        bmax[d] = hi[d];
                    }
                }
            }
            for (int d = 0; d < 7; d++) {
                l += Math.abs(bmax[d] - bmin[d]);
            }
        }
        return l;
    }

    @SuppressWarnings("unchecked")
    private static final java.util.Comparator<Item>[] CHAINS = new java.util.Comparator[7];

    static {
        for (int k = 0; k < 7; k++) {
            int first = k;
            CHAINS[k] = (x, y) -> {
                long[] kx = x.keys;
                long[] ky = y.keys;
                for (int i = 0; i < 7; i++) {
                    int d = first + i;
                    if (d >= 7) {
                        d -= 7;
                    }
                    int c = Long.compare(kx[d], ky[d]);
                    if (c != 0) {
                        return c;
                    }
                }
                return 0;
            };
        }
    }

    /** RTree.buildParameterSpace: per axis the smallest minimum and the largest maximum of the children. */
    public static List<Climate.Parameter> box(List<?> children, Function<Object, Climate.Parameter[]> space,
                                              Operation<List<Climate.Parameter>> original) {
        if (children.size() < 2 || !usable()) {
            return original.call(children); // empty: vanilla's error; one child: vanilla hands back its own parameters
        }
        try {
            List<Climate.Parameter> r = box(children, space);
            return r;
        } catch (Throwable t) {
            Guard.fail(Feature.JOIN_BIOME_TREE, t);
            return original.call(children);
        }
    }

    static List<Climate.Parameter> box(List<?> children, Function<Object, Climate.Parameter[]> space) {
        long[] min = new long[7];
        long[] max = new long[7];
        Climate.Parameter[] ps = space.apply(children.get(0));
        for (int k = 0; k < 7; k++) {
            min[k] = ps[k].min();
            max[k] = ps[k].max();
        }
        for (int i = 1, n = children.size(); i < n; i++) {
            ps = space.apply(children.get(i));
            for (int k = 0; k < 7; k++) {
                Climate.Parameter p = ps[k];
                min[k] = Math.min(p.min(), min[k]);
                max[k] = Math.max(p.max(), max[k]);
            }
        }
        List<Climate.Parameter> r = new ArrayList<>(7);
        for (int k = 0; k < 7; k++) {
            r.add(new Climate.Parameter(min[k], max[k]));
        }
        return r;
    }
}
