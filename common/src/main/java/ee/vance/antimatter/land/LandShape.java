package ee.vance.antimatter.land;

import java.util.Arrays;

/**
 * The form of land nobody has been to, as exactly as the game will make it. The game works out how dense its terrain is at the corners of cells and goes in straight lines between them, and
 * so does this, with every overhang, arch and island in it. Only what can be seen from outside is worked out: from the open sky sideways and on through the air, as deep as the
 * lowest surface around. So a cave costs nothing and a flat meadow hardly more than its heights.
 */
final class LandShape {
    /** So many blocks of air are seen as air, and so many of ground as something. */
    private static final int ROOM = LandReader.ROOM, THIN = 2;
    /** So many things one above the other in a column at most, with the ground. */
    static final int MOST = 3;
    /** So many blocks apart corners are looked through from the very top in steps of so many: something may hang above everything around it. */
    private static final int POSTS = 16;

    private final LandSeed.Density density;
    private final int tall, low, levels;
    /** From this level on upwards there is nothing but air. */
    private final int sky;
    /** The corners in use, {@code n} by {@code n}, {@code wide} blocks apart. */
    private int x0, z0, n, wide;
    private double[] value = new double[0];
    /** Air that is connected to the open sky. */
    private boolean[] open = new boolean[0];
    /** From this level on upwards all is air, and the lowest level with open air. */
    private int[] top = new int[0], deepest = new int[0];
    private int[] todo = new int[256];
    private int waiting, posts, lowest;

    /** @param tall the height of the game's cells in blocks, {@code low} and {@code high}: the world's lowest and highest block */
    LandShape(LandSeed.Density density, int tall, int low, int high) {
        this.density = density;
        this.tall = tall;
        this.low = low;
        levels = (high - low) / tall + 1;
        int k = levels - 1;
        while (k > 1 && same(low + (k - 1) * tall)) k--;
        sky = k;
    }

    /** Near the top of most worlds the formula is a plain number: there is air at this height everywhere. */
    private boolean same(int y) {
        double v = density.at(0, y, 0);
        if (v > 0) return false;
        for (int i = 1; i < 12; i++) if (density.at((i * 7919 % 4001 - 2000) * 16, y, (i * 104729 % 4001 - 2000) * 16) != v) return false;
        return true;
    }

    /** Works out the corners of a square of land. */
    void look(int x0, int z0, int n, int wide) {
        this.x0 = x0;
        this.z0 = z0;
        this.n = n;
        this.wide = wide;
        int corners = n * n;
        if (top.length < corners) {
            value = new double[corners * levels];
            open = new boolean[corners * levels];
            top = new int[corners];
            deepest = new int[corners];
        }
        Arrays.fill(value, 0, corners * levels, Double.NaN);
        Arrays.fill(open, 0, corners * levels, false);
        Arrays.fill(top, 0, corners, -1);
        posts = Math.max(1, POSTS / wide);
        for (int j = 0; j < n; j += posts) for (int i = 0; i < n; i += posts) post(j * n + i);
        for (int c = 0; c < corners; c++) if (top[c] < 0) surface(c);
        waiting = 0;
        lowest = levels;
        for (int c = 0; c < corners; c++) lowest = Math.min(lowest, top[c]);
        for (int c = 0; c < corners; c++) {
            deepest[c] = top[c];
            for (int k = top[c]; k < levels; k++) open[c * levels + k] = true;
            push(c, top[c], levels - 1);
        }
        // Nobody knows where the air at the edge goes on to. Filled up it would be a wall where the next piece has none.
        for (int i = 0; i < n; i++) {
            spread(i, lowest, levels - 1);
            spread(corners - 1 - i, lowest, levels - 1);
            spread(i * n, lowest, levels - 1);
            spread(i * n + n - 1, lowest, levels - 1);
        }
        while (waiting > 0) {
            int to = todo[--waiting], from = todo[--waiting], c = todo[--waiting], i = c % n, j = c / n;
            if (i > 0) spread(c - 1, from, to);
            if (i < n - 1) spread(c + 1, from, to);
            if (j > 0) spread(c - n, from, to);
            if (j < n - 1) spread(c + n, from, to);
        }
    }

    private double at(int c, int k) {
        int i = c * levels + k;
        double v = value[i];
        if (v == v) return v;
        // The game interpolates against the density just above the build limit.
        // A fixed -1 flattens amplified peaks by most of a cell. Keep the top open.
        v = density.at(x0 + c % n * wide, low + k * tall, z0 + c / n * wide);
        return value[i] = k >= levels - 1 ? Math.min(-1e-12, v) : v;
    }

    /** From the top down in double steps. */
    private void post(int c) {
        int k = sky, step = Math.max(1, POSTS / tall);
        while (k > 0 && at(c, k) <= 0) k = Math.max(0, k - step);
        if (at(c, k) <= 0) k = -1;
        else while (k + 1 < levels && at(c, k + 1) > 0) k++;
        top[c] = k + 1;
    }

    /** From a little above what is around it. */
    private void surface(int c) {
        int i = c % n, j = c / n, a = i / posts * posts, b = j / posts * posts, k = 0;
        for (int v = b; v <= b + posts; v += posts) for (int u = a; u <= a + posts; u += posts) if (u < n && v < n) k = Math.max(k, top[v * n + u]);
        if (i > 0) k = Math.max(k, top[c - 1]);
        if (j > 0) k = Math.max(k, top[c - n]);
        k = Math.min(levels - 1, k + 1);
        while (k < levels - 1 && at(c, k) > 0) k++;
        while (k > 0 && at(c, k - 1) <= 0) k--;
        top[c] = k;
    }

    /** Beside open air from level {@code from} to {@code to} there is open air too, as far as there is any. */
    private void spread(int c, int from, int to) {
        for (int k = Math.min(to, top[c] - 1), end = Math.max(from, lowest); k >= end; k--) {
            if (open[c * levels + k] || at(c, k) > 0) continue;
            int down = k, up = k;
            while (down > lowest && at(c, down - 1) <= 0 && !open[c * levels + down - 1]) down--;
            while (up < top[c] - 1 && at(c, up + 1) <= 0 && !open[c * levels + up + 1]) up++;
            Arrays.fill(open, c * levels + down, c * levels + up + 1, true);
            deepest[c] = Math.min(deepest[c], down);
            push(c, down, up);
            k = down;
        }
    }

    private void push(int c, int from, int to) {
        if (waiting + 3 > todo.length) todo = Arrays.copyOf(todo, todo.length * 2);
        todo[waiting++] = c;
        todo[waiting++] = from;
        todo[waiting++] = to;
    }

    /** The height of the ground at a corner, {@link LandGround#NONE}: there is none. */
    int height(int c) {
        int k = top[c];
        if (k == 0) return LandGround.NONE;
        double below = at(c, k - 1), above = at(c, k);
        return low + (k - 1) * tall + (int) Math.ceil(tall * below / (below - above));
    }

    /**
     * What stands at a block's place, from above: the height of each thing and of its lower side, which for the last one is {@link LandGround#NONE}, the ground.
     *
     * @return how many there are, 0: nothing at all
     */
    int column(int x, int z, int[] tops, int[] unders) {
        int i = Math.min(n - 2, (x - x0) / wide), j = Math.min(n - 2, (z - z0) / wide), a = j * n + i, b = a + 1, c = a + n, d = c + 1;
        double u = (double) (x - x0 - i * wide) / wide, v = (double) (z - z0 - j * wide) / wide;
        double wa = (1 - u) * (1 - v), wb = u * (1 - v), wc = (1 - u) * v, wd = u * v;
        int k = Math.max(Math.max(top[a], top[b]), Math.max(top[c], top[d])), end = Math.min(Math.min(deepest[a], deepest[b]), Math.min(deepest[c], deepest[d])), count = 0;
        boolean solid = false;
        double above = mean(a, b, c, d, k, wa, wb, wc, wd);
        for (; k > 0 && k >= end; k--) {
            boolean seen = false;
            for (int q = k - 1; q <= k; q++) seen |= open[a * levels + q] | open[b * levels + q] | open[c * levels + q] | open[d * levels + q];
            double below = mean(a, b, c, d, k - 1, wa, wb, wc, wd);
            int floor = low + (k - 1) * tall;
            if (!seen) {
                // No air of the outside is here: whatever else there may be, it is ground.
                if (!solid) {
                    solid = true;
                    count = begin(tops, unders, count, floor + tall);
                }
            } else for (int y = tall - 1; y >= 0; y--) {
                boolean here = below + (above - below) * y / tall > 0;
                if (here == solid) continue;
                solid = here;
                if (here) count = begin(tops, unders, count, floor + y + 1);
                else if (tops[count - 1] - (floor + y + 1) < THIN) count--;
                else unders[count - 1] = floor + y + 1;
            }
            above = below;
        }
        if (!solid) {
            if (k <= 0) return 0 == count ? 0 : count;
            count = begin(tops, unders, count, low + k * tall);
        }
        unders[count - 1] = LandGround.NONE;
        return count;
    }

    private static int begin(int[] tops, int[] unders, int count, int top) {
        if (count > 0 && unders[count - 1] - top < ROOM) return count; // no air one would see: it goes on
        if (count == MOST) return count; // more than anybody can tell apart: the last one goes on
        tops[count] = top;
        return count + 1;
    }

    private double mean(int a, int b, int c, int d, int k, double wa, double wb, double wc, double wd) {
        double v = 0;
        if (wa > 0) v += wa * at(a, k);
        if (wb > 0) v += wb * at(b, k);
        if (wc > 0) v += wc * at(c, k);
        if (wd > 0) v += wd * at(d, k);
        return v;
    }
}
