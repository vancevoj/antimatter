package rip.antimatter.worldgen;

import net.minecraft.world.level.biome.Climate;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * The game's biome search tree as flat numbers. Same boxes, same order of children, so the first box in the game's order
 * that is as near as possible is the same one; only the way to it is shorter: a box is given up as soon as the part of
 * its distance that is known is not better than the best so far.
 *
 * <p>Leaves that start and end at the same depth form a layer (the overworld has four). For a column of points that only
 * differ in depth, the nearest leaf of a layer is the same at every depth, because the depth adds the same number to all
 * of them. So one search per layer answers the whole column.
 */
public final class ClimateTree {
    /** The leaves of one depth range, in the game's order. */
    public static final class Layer {
        public final long low;
        /** The high side minus one: the game counts the high side as outside by one. */
        public final long high;
        public final ClimateTree tree;
        /** The number of each leaf in the whole tree; ascending, so it is the game's order. */
        public final int[] leaf;

        private Layer(long low, long high, List<Climate.RTree.Leaf<?>> leaves, int[] leaf) {
            this.low = low;
            this.high = high;
            this.leaf = leaf;
            this.tree = new ClimateTree(leaves);
        }
    }

    /** Six axes with two numbers each: the low side and the high side minus one. */
    private static final int STRIDE = 12;
    private static final long LIMIT = 1 << 28;
    private static final int GROUP = 16;
    private static final int MOST_LAYERS = 24;

    /** Boxes of the children of all inner nodes, one node after the other; a node is the range {@code from[n]} to {@code to[n]}. */
    private final int[] box;
    /** The square of the seventh distance, which belongs to the box alone (the target's offset is always 0). */
    private final long[] offset;
    /** For a child: its node number, or -1 - (number of its leaf). */
    private final int[] next;
    private final int[] from;
    private final int[] to;
    /** Box number of each leaf. */
    private final int[] own;
    /** All leaves in the game's order; empty in the tree of a layer. */
    public final Climate.RTree.Leaf<?>[] leaves;
    private final IdentityHashMap<Climate.RTree.Leaf<?>, Integer> numbers = new IdentityHashMap<>();
    /** Null when there are too many depth ranges for layers to pay. */
    public final Layer[] layers;

    /** The whole tree, node for node as the game has it. */
    private ClimateTree(Climate.RTree.Node<?> root) {
        List<Climate.RTree.Node<?>> boxes = new ArrayList<>();
        List<int[]> ranges = new ArrayList<>();
        List<Integer> next = new ArrayList<>();
        List<Climate.RTree.Node<?>> open = new ArrayList<>();
        List<Climate.RTree.Leaf<?>> found = new ArrayList<>();
        collect(root, found);
        this.leaves = found.toArray(new Climate.RTree.Leaf<?>[0]);
        for (int l = 0; l < this.leaves.length; l++) {
            this.numbers.put(this.leaves[l], l);
        }
        if (root instanceof Climate.RTree.SubTree<?>) {
            open.add(root);
        } else {
            boxes.add(root);
            next.add(-1);
            ranges.add(new int[] {0, 1});
        }
        for (int n = 0; n < open.size(); n++) {
            Climate.RTree.Node<?>[] children = ((Climate.RTree.SubTree<?>) open.get(n)).children;
            ranges.add(new int[] {boxes.size(), boxes.size() + children.length});
            for (Climate.RTree.Node<?> c : children) {
                boxes.add(c);
                if (c instanceof Climate.RTree.Leaf<?> leaf) {
                    next.add(-1 - this.numbers.get(leaf));
                } else {
                    next.add(open.size());
                    open.add(c);
                }
            }
        }
        int size = boxes.size();
        this.box = new int[size * STRIDE];
        this.offset = new long[size];
        this.next = next.stream().mapToInt(Integer::intValue).toArray();
        this.from = ranges.stream().mapToInt(r -> r[0]).toArray();
        this.to = ranges.stream().mapToInt(r -> r[1]).toArray();
        this.own = new int[this.leaves.length];
        for (int i = 0; i < size; i++) {
            this.fill(i, boxes.get(i).parameterSpace, true);
            if (this.next[i] < 0) {
                this.own[-1 - this.next[i]] = i;
            }
        }
        this.layers = this.layers();
    }

    /** The tree of a layer: its leaves in their order, sixteen to a node; the depth counts nothing. */
    private ClimateTree(List<Climate.RTree.Leaf<?>> leaves) {
        this.leaves = new Climate.RTree.Leaf<?>[0];
        this.layers = null;
        List<int[]> levels = new ArrayList<>();   // first box and number of boxes, from the top down
        int count = leaves.size(), total = 0;
        for (int n = count; ; n = (n + GROUP - 1) / GROUP) {
            levels.add(0, new int[] {0, n});
            total += n;
            if (n <= GROUP) {
                break;
            }
        }
        int nodes = 1, at = 0;
        for (int[] l : levels) {
            l[0] = at;
            at += l[1];
        }
        for (int i = 0; i < levels.size() - 1; i++) {
            nodes += levels.get(i)[1];
        }
        this.box = new int[total * STRIDE];
        this.offset = new long[total];
        this.next = new int[total];
        this.from = new int[nodes];
        this.to = new int[nodes];
        this.own = new int[count];
        this.to[0] = levels.get(0)[1];
        int bottom = levels.get(levels.size() - 1)[0];
        for (int i = 0; i < count; i++) {
            this.fill(bottom + i, leaves.get(i).parameterSpace, false);
            this.next[bottom + i] = -1 - i;
            this.own[i] = bottom + i;
        }
        int node = nodes;
        for (int d = levels.size() - 2; d >= 0; d--) {   // from the level above the leaves to the top
            int[] up = levels.get(d), down = levels.get(d + 1);
            node -= up[1];
            for (int i = 0; i < up[1]; i++) {
                int b = up[0] + i, n = node + i;
                this.next[b] = n;
                this.from[n] = down[0] + i * GROUP;
                this.to[n] = Math.min(this.from[n] + GROUP, down[0] + down[1]);
                this.offset[b] = Long.MAX_VALUE;
                for (int c = this.from[n]; c < this.to[n]; c++) {
                    this.offset[b] = Math.min(this.offset[b], this.offset[c]);
                    for (int a = 0; a < STRIDE; a += 2) {
                        int o = b * STRIDE + a, p = c * STRIDE + a;
                        this.box[o] = c == this.from[n] ? this.box[p] : Math.min(this.box[o], this.box[p]);
                        this.box[o + 1] = c == this.from[n] ? this.box[p + 1] : Math.max(this.box[o + 1], this.box[p + 1]);
                    }
                }
            }
        }
    }

    private static void collect(Climate.RTree.Node<?> node, List<Climate.RTree.Leaf<?>> out) {
        if (node instanceof Climate.RTree.Leaf<?> leaf) {
            out.add(leaf);
        } else {
            for (Climate.RTree.Node<?> c : ((Climate.RTree.SubTree<?>) node).children) {
                collect(c, out);
            }
        }
    }

    private Layer[] layers() {
        List<long[]> ranges = new ArrayList<>();
        List<List<Integer>> members = new ArrayList<>();
        for (int l = 0; l < this.leaves.length; l++) {
            Climate.Parameter p = this.leaves[l].parameterSpace[4];
            int k = 0;
            while (k < ranges.size() && !(ranges.get(k)[0] == p.min() && ranges.get(k)[1] == p.max())) {
                k++;
            }
            if (k == ranges.size()) {
                if (k == MOST_LAYERS) {
                    return null;
                }
                ranges.add(new long[] {p.min(), p.max()});
                members.add(new ArrayList<>());
            }
            members.get(k).add(l);
        }
        Layer[] out = new Layer[ranges.size()];
        for (int k = 0; k < out.length; k++) {
            List<Climate.RTree.Leaf<?>> of = new ArrayList<>();
            for (int l : members.get(k)) {
                of.add(this.leaves[l]);
            }
            out[k] = new Layer(ranges.get(k)[0], ranges.get(k)[1], of, members.get(k).stream().mapToInt(Integer::intValue).toArray());
        }
        return out;
    }

    /** Both ends of a climate parameter belong to the interval in 26.3. */
    private void fill(int i, Climate.Parameter[] p, boolean depth) {
        for (int a = 0; a < 6; a++) {
            this.box[i * STRIDE + a * 2] = depth || a != 4 ? narrow(p[a].min()) : (int) -LIMIT - 1;
            this.box[i * STRIDE + a * 2 + 1] = depth || a != 4 ? narrow(p[a].max()) : (int) LIMIT + 1;
        }
        narrow(p[6].min());
        narrow(p[6].max());
        long d = p[6].distance(0L);
        this.offset[i] = d * d;
    }

    private static int narrow(long v) {
        if (v < -LIMIT || v > LIMIT) {
            throw new IllegalArgumentException("a biome parameter out of the usual range");
        }
        return (int) v;
    }

    /** Whether the flat search may be asked with this number. */
    public static boolean usual(long v) {
        return v >= -LIMIT && v <= LIMIT;
    }

    /** The flat tree, or null when the parameters are out of the range it is made for. */
    public static ClimateTree of(Climate.RTree<?> tree) {
        try {
            return new ClimateTree(tree.root);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The number of a leaf, -1 for none. */
    public int number(Climate.RTree.Leaf<?> leaf) {
        Integer n = leaf == null ? null : this.numbers.get(leaf);
        return n == null ? -1 : n;
    }

    /** The game's distance along one axis. */
    public static long side(long target, long high, long low) {
        return Math.max(Math.max(target - high, low - target), 0L);
    }

    public long distance(int leaf, long t0, long t1, long t2, long t3, long t4, long t5) {
        return this.distance(this.own[leaf], t0, t1, t2, t3, t4, t5, Long.MAX_VALUE);
    }

    /** The game's distance of a box, or something not below {@code enough} when the distance is not below it. */
    private long distance(int i, long t0, long t1, long t2, long t3, long t4, long t5, long enough) {
        int[] b = this.box;
        int o = i * STRIDE;
        long d2 = side(t2, b[o + 5], b[o + 4]), d3 = side(t3, b[o + 7], b[o + 6]);
        long d = this.offset[i] + d2 * d2 + d3 * d3;
        if (d >= enough) {
            return d;
        }
        long d0 = side(t0, b[o + 1], b[o]), d1 = side(t1, b[o + 3], b[o + 2]);
        d += d0 * d0 + d1 * d1;
        if (d >= enough) {
            return d;
        }
        long d4 = side(t4, b[o + 9], b[o + 8]), d5 = side(t5, b[o + 11], b[o + 10]);
        return d + d4 * d4 + d5 * d5;
    }

    /**
     * The first leaf in the game's order among the nearest ones, when the nearest are nearer than {@code best[0]}; -1
     * otherwise. The game replaces its best leaf only by a nearer one, so without a candidate it ends at that leaf too.
     * Afterwards {@code best[0]} is its distance.
     */
    public int first(long t0, long t1, long t2, long t3, long t4, long t5, long[] best) {
        int box = this.first(0, t0, t1, t2, t3, t4, t5, best, -1);
        return box < 0 ? -1 : -1 - this.next[box];
    }

    private int first(int node, long t0, long t1, long t2, long t3, long t4, long t5, long[] best, int found) {
        long min = best[0];
        for (int i = this.from[node], end = this.to[node]; i < end; i++) {
            long d = this.distance(i, t0, t1, t2, t3, t4, t5, min);
            if (d < min) {
                int n = this.next[i];
                if (n < 0) {
                    best[0] = min = d;
                    found = i;
                } else {
                    found = this.first(n, t0, t1, t2, t3, t4, t5, best, found);
                    min = best[0];
                }
            }
        }
        return found;
    }
}
