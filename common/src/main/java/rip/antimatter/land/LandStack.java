package rip.antimatter.land;

import rip.antimatter.early.Old;

import java.util.Arrays;

/**
 * What lies below land that hangs in the air: an overhang, an arch, an island, a bridge. Such a column has several floors. An array of columns is as long as it has
 * floors: first all columns as one sees them from above, then, in the same order, what is below each that hangs, and so on. 0: nothing more is known below.
 * <p>A floor in the air is ground that floats ({@link LandColumn#floating}): it says how thick it is and how high the next one below it is. A tree or water on it is
 * a floor of its own above it. The last one stands on the ground.
 */
public final class LandStack {
    /** So many floors at most: something that grows, what it stands on, one more in the air, and the ground. */
    static final int MOST = 4;
    /** Up to this level half of a column is enough for what hangs: thin bridges are still there, two and four blocks wide. In wider ones it takes more, or they would grow with every level. */
    private static final int HALF = 2;

    LandStack() {
    }

    static int floors(long[] c, int n) {
        return c.length / n;
    }

    /** Floor {@code k} of column {@code i} of {@code n}. */
    static long at(long[] c, int n, int i, int k) {
        int at = k * n + i;
        return at < c.length ? c[at] : 0;
    }

    /** Puts floors into column {@code i}, in a longer array if there are more than before. Returns the array that has them. */
    static long[] put(long[] c, int n, int i, long[] floors, int count) {
        if (count * n > c.length) c = Arrays.copyOf(c, count * n);
        for (int k = 0; k * n < c.length; k++) c[k * n + i] = k < count ? floors[k] : 0;
        return c;
    }

    /** Only one floor from now on. */
    static void put(long[] c, int n, int i, long v) {
        c[i] = v;
        for (int at = i + n; at < c.length; at += n) c[at] = 0;
    }

    /** All floors of a column of another array. */
    static long[] copy(long[] from, int fromSize, int fromAt, long[] to, int toSize, int toAt) {
        int floors = 1;
        while (floors * fromSize + fromAt < from.length && from[floors * fromSize + fromAt] != 0) floors++;
        if (floors * toSize > to.length) to = Arrays.copyOf(to, floors * toSize);
        for (int k = 0; k * toSize < to.length; k++) to[k * toSize + toAt] = k < floors ? from[k * fromSize + fromAt] : 0;
        return to;
    }

    /**
     * Adds something that hangs in the air, as one floor or, when it is thicker than one can say, as two.
     *
     * @param v      its surface, as ground that stands
     * @param under  the height of its lower side, {@code next}: of what is below it
     * @param needed how many floors still come after it
     * @return how many floors there are now
     */
    static int hang(long[] floors, int n, long v, int under, int next, int needed) {
        int top = LandColumn.top(v), most = LandColumn.MOST_THICK;
        if (top - under > most && n + 1 + needed < MOST) {
            floors[n++] = LandColumn.floating(v, top - most, most);
            v = LandColumn.at(v, top -= most);
        }
        floors[n++] = LandColumn.floating(v, next, top - under);
        return n;
    }

    /** Without floors nobody uses. */
    static long[] trim(long[] c, int n) {
        int floors = floors(c, n);
        while (floors > 1) {
            boolean any = false;
            for (int i = (floors - 1) * n; i < floors * n && !any; i++) any = c[i] != 0;
            if (any) break;
            floors--;
        }
        return floors * n == c.length ? c : Arrays.copyOf(c, floors * n);
    }

    // ---- four columns as one

    /** Everything in the air in four columns. {@code surface}: what one sees from above, {@code slab}: what it is made of. */
    private final int[] of = new int[4 * MOST], top = new int[4 * MOST], bottom = new int[4 * MOST];
    private final long[] surface = new long[4 * MOST], slab = new long[4 * MOST], ground = new long[4];
    private final int[] floor = new int[4];
    private int count;
    final long[] out = new long[MOST];

    /**
     * Four columns with everything below them as one of twice the size, in {@link #out} from above to below. What hangs stays in the air if it is there in most of the four (close by: in
     * half of them). Solid ground at its height counts for it: an overhang is part of its cliff. The ground below is joined by itself, so nothing in the air ever reaches down to it.
     *
     * @param level the level the column is for
     * @return how many floors it has
     */
    int merge(long[] c, int n, int a, int b, int d, int e, int level) {
        long v0 = c[a], v1 = c[b], v2 = c[d], v3 = c[e];
        if (c.length == n && (v0 | v1 | v2 | v3) >= 0 || !hangs(c, n, a) && !hangs(c, n, b) && !hangs(c, n, d) && !hangs(c, n, e)) {
            out[0] = LandColumn.merge(v0, v1, v2, v3, level);
            return 1;
        }
        count = 0;
        int known = 0, low = Integer.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            int at = i == 0 ? a : i == 1 ? b : i == 2 ? d : e;
            collect(c, n, at, i, level);
            if (c[at] != 0) known++;
            if (floor[i] != Integer.MIN_VALUE) low = Math.min(low, floor[i]);
        }
        long below = LandColumn.merge(ground[0], ground[1], ground[2], ground[3], level);
        int covered = 0, dim = 0;
        for (int i = 0; i < 4; i++) {
            int at = i == 0 ? a : i == 1 ? b : i == 2 ? d : e;
            if (ground[i] == 0 || ground[i] == c[at] || !LandColumn.solid(ground[i]) || LandColumn.kind(ground[i]) == LandColumn.TREE) continue;
            covered++;
            dim += LandColumn.dim(ground[i]);
        }
        int base = below == 0 ? low : LandColumn.base(below), need = level <= HALF ? (known + 1) / 2 : known / 2 + 1, slabs = 0, room = Math.max(2, 1 << level - 1);
        long first = 0, firstSlab = 0, second = 0, secondSlab = 0;
        while (slabs < 2) {
            int best = -1, most = 0;
            for (int i = 0; i < count; i++) {
                if (of[i] < 0) continue;
                int here = 0;
                for (int k = 0; k < 4; k++) if (floor[k] != Integer.MIN_VALUE && floor[k] > bottom[i] + (top[i] - bottom[i]) / 2) here |= 1 << k;
                for (int k = 0; k < count; k++) if (of[k] >= 0 && together(i, k, level)) here |= 1 << of[k];
                int votes = Integer.bitCount(here);
                if (votes < need || votes < most || votes == most && top[i] <= top[best]) continue;
                best = i;
                most = votes;
            }
            if (best < 0) break;
            long s0 = 0, s1 = 0, s2 = 0, s3 = 0, m0 = 0, m1 = 0, m2 = 0, m3 = 0;
            int lows = 0, tops = 0, members = 0, seedTop = top[best], seedLow = bottom[best];
            for (int k = 0; k < count; k++) {
                if (of[k] < 0 || apart(seedTop, seedLow, top[k], bottom[k]) >= step(level)) continue;
                switch (of[k]) {
                    case 0: {
                        s0 = surface[k];
                        m0 = slab[k];
                        break;
                    }
                    case 1: {
                        s1 = surface[k];
                        m1 = slab[k];
                        break;
                    }
                    case 2: {
                        s2 = surface[k];
                        m2 = slab[k];
                        break;
                    }
                    default: {
                        s3 = surface[k];
                        m3 = slab[k];
                        break;
                    }
                }
                lows += bottom[k];
                tops += top[k];
                members++;
                of[k] = -1;
            }
            long made = LandColumn.merge(m0, m1, m2, m3, level), seen = LandColumn.merge(s0, s1, s2, s3, level);
            int upper = Old.ceilDiv(tops, members), under = Math.floorDiv(lows, members);
            made = LandColumn.floating(LandColumn.at(made, upper), 0, Math.max(1, upper - under));
            seen = LandColumn.kind(seen) == LandColumn.GROUND ? 0 : LandColumn.at(seen, LandColumn.top(seen), upper);
            if (slabs++ == 0) {
                first = seen;
                firstSlab = made;
            } else {
                second = seen;
                secondSlab = made;
            }
        }
        if (slabs == 2 && LandColumn.top(secondSlab) > LandColumn.top(firstSlab)) {
            long s = first, m = firstSlab;
            first = second;
            firstSlab = secondSlab;
            second = s;
            secondSlab = m;
        }
        if (slabs == 2 && LandColumn.under(firstSlab) - LandColumn.top(secondSlab) < room) {
            // No air is seen between them: they are one.
            firstSlab = LandColumn.floating(firstSlab, 0, LandColumn.top(firstSlab) - Math.min(LandColumn.under(firstSlab), LandColumn.under(secondSlab)));
            slabs = 1;
        }
        // What reaches the ground stands on it.
        if (slabs == 2 && LandColumn.under(secondSlab) - base < room) {
            below = stand(below, second, secondSlab, base);
            base = LandColumn.base(below);
            slabs = 1;
        }
        if (slabs == 1 && LandColumn.under(firstSlab) - base < room) {
            below = stand(below, first, firstSlab, base);
            slabs = 0;
        }
        int k = 0;
        if (slabs > 0) {
            if (first != 0) out[k++] = first;
            out[k++] = LandColumn.floating(firstSlab, slabs == 2 ? LandColumn.top(secondSlab) : base, LandColumn.thick(firstSlab));
            if (slabs == 2) {
                // A tree on the lower of the two has to go when there is no room for it: what it stands on is more to see.
                if (second != 0 && k < MOST - 2) out[k++] = second;
                out[k++] = LandColumn.floating(secondSlab, base, LandColumn.thick(secondSlab));
            }
        }
        if (below != 0) out[k] = k == 0 || covered == 0 ? below : LandColumn.dim(below, (dim + covered / 2) / covered);
        return below != 0 ? k + 1 : k;
    }

    private static boolean hangs(long[] c, int n, int i) {
        return LandColumn.floating(c[i]) || i + n < c.length && c[i + n] != 0;
    }

    private static long stand(long below, long grown, long slab, int base) {
        if (LandColumn.top(slab) <= base) return below;
        return grown != 0 ? grown : LandColumn.grounded(slab);
    }

    private static int step(int level) {
        return Old.clamp(1 << level, 4, 16);
    }

    private boolean together(int a, int b, int level) {
        return apart(top[a], bottom[a], top[b], bottom[b]) < step(level);
    }

    /** How much air is between two things in the air, below 0 where they have blocks at the same height. */
    private static int apart(int topA, int lowA, int topB, int lowB) {
        return Math.max(lowA - topB, lowB - topA);
    }

    private void collect(long[] c, int n, int at, int i, int level) {
        ground[i] = 0;
        floor[i] = Integer.MIN_VALUE;
        long grown = 0;
        for (int k = at; k < c.length; k += n) {
            long v = c[k];
            if (v == 0) break;
            if (LandColumn.floating(v)) {
                int t = LandColumn.top(v), low = LandColumn.under(v);
                long plain = LandColumn.grounded(v), face = plain;
                if (grown != 0) {
                    // Farther away what grows on it only makes it higher, and green.
                    if (level <= LandMesher.SHAPES) face = grown;
                    else if (LandColumn.kind(grown) == LandColumn.TREE) {
                        plain = face = LandColumn.grounded(LandColumn.leafy(v, grown));
                        t = LandColumn.top(grown);
                    }
                }
                of[count] = i;
                top[count] = t;
                bottom[count] = low;
                surface[count] = face;
                slab[count++] = plain;
                grown = 0;
                floor[i] = LandColumn.ground(v);
                ground[i] = 0;
                continue;
            }
            if (k + n < c.length && c[k + n] != 0) {
                grown = v;
                continue;
            }
            ground[i] = v;
            floor[i] = LandColumn.solid(v) ? LandColumn.base(v) : Integer.MIN_VALUE;
        }
    }
}
