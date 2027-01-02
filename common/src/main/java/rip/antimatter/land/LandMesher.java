package rip.antimatter.land;

import rip.antimatter.early.Old;

import java.util.Arrays;

/**
 * Makes rectangles out of the columns of one piece: tops of equal height and colour joined to large ones, and walls where
 * a neighbour is lower. A rectangle is two whole numbers:
 * <pre>
 * first   bits  0 to  4 x, 5 to 9 z (in columns), 10 to 14 width less one, 15 to 19 length less one
 *         bits 20 to 22 side (0 top, 1 north, 2 south, 3 west, 4 east), 23 to 26 block light, 27 to 31 what it looks like ({@link LandSkin})
 * second  bits  0 to 15 colour (5, 6, 5 bits), 16 to 27 height of the upper edge plus 2048, 28 to 31 see below
 * </pre>
 * Of a top bit 28 of the second number says that it looks down (the lower side of a crown), and bits 29 to 31 how steep the ground is there: how much of its sides is seen
 * beside it ({@link #slope}). A wall has no length of its own: those five bits and the last two of the second number say how far down it goes, and bits 28 and 29 how
 * far it is from there to the next step up ({@link #run}). A higher wall is several rectangles.
 * <p>Three sides are special. 5 is the surface of water: the colour is the biome's, bits 27 to 30 of the first number say how deep it is
 * (as far as light goes) and bits 29 to 31 of the second what lies under it. 6 is the ground below the surface where real chunks may
 * stand beside it, seen through their water: bits 15 and 16 say which way it looks, the lowest eight bits of the second how far down it goes, and
 * what the water around there is like is said in {@link #below}.
 * 7 is a side of a trunk, one or two blocks wide however wide the column is: bits 10 and 11 say where in the column it stands, 12 and 13 the same for z, bit 14 that it is
 * two blocks wide, bits 28 and 29 of the second number which way it looks. How far down it goes is said as for a wall, and bits 27 to 29 of the first number which tree it is.
 * <p>The first place of every page of 64 holds the piece's own place in the world instead of a
 * rectangle, so the graphics card finds it without a second table.
 *
 * <p>In columns of one and two blocks (level {@link #SHAPES}) a tree is a crown in the air with a trunk below it, over ground that goes on beneath in its shade. In wider columns, which are looked
 * at from so far away that a tree is smaller than a few pixels, it is a pillar, whose lower part is as dark as it is below a crown: on walls of leaves the two bits say how thick the crown
 * is ({@link #thick}) and not how far it is to the next step.
 */
public final class LandMesher {
    /** Tops, four sides, what looks down, the skirts of the four sides, and what the four sides need beside real chunks ({@link #BORDERS}). */
    public static final int PAGE = 64, SIDES = 5, DOWN = 5, SKIRTS = 6, BORDERS = 10, GROUPS = 14, RIM = LandKey.SIZE + 2, SURFACE = 5, BELOW = 6, TRUNK = 7;
    static final int SHAPES = 1;
    private static final int N = LandKey.SIZE, MOST_DROP = (1 << 7) - 1, UNDER = 1 << 28;

    /** A finished piece. {@code starts[side]} to {@code starts[side + 1]}: the places of that side. {@code kinds}: what each is made of ({@link LandKind}). */
    public static final class Mesh {
        private final long key;
        private final int[] slots;
        private final int count;
        private final int[] starts;
        private final int low;
        private final int high;
        private final byte[] kinds;

        public Mesh(long key, int[] slots, int count, int[] starts, int low, int high, byte[] kinds) {
            this.key = key;
            this.slots = slots;
            this.count = count;
            this.starts = starts;
            this.low = low;
            this.high = high;
            this.kinds = kinds;
        }

        public long key() { return key; }
        public int[] slots() { return slots; }
        public int count() { return count; }
        public int[] starts() { return starts; }
        public int low() { return low; }
        public int high() { return high; }
        public byte[] kinds() { return kinds; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Mesh)) return false;
            Mesh that = (Mesh) value;
            return this.key == that.key
                    && java.util.Objects.equals(this.slots, that.slots)
                    && this.count == that.count
                    && java.util.Objects.equals(this.starts, that.starts)
                    && this.low == that.low
                    && this.high == that.high
                    && java.util.Objects.equals(this.kinds, that.kinds);
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.key, this.slots, this.count, this.starts, this.low, this.high, this.kinds);
        }

        public boolean empty() {
            return count == 0;
        }
    }

    private final int[] looks = new int[N * N], heights = new int[N * N];
    private final int[] edgeLook = new int[N], edgeTop = new int[N], edgeLow = new int[N];
    /** The lower part of the same walls where it is made of something else: stone under the earth, earth under a crown. */
    private final int[] footLook = new int[N], footTop = new int[N], footLow = new int[N];
    private static final int NO_FOOT = Integer.MIN_VALUE;
    private boolean feet;
    private final boolean[] edgeWet = new boolean[N];
    private int[] out = new int[4096];
    private byte[] kinds = new byte[2048];
    private int count, first, second;
    /** Water is never deeper than this for whoever can look into it (a shader pack): no light of the sky comes further down ({@link #light}). */
    static final int DEEP = 15, DEEP_FLOOR = 32;
    // Keep the same four bits in each mesh. Shallows need block precision.
    // In clear shader water the sea floor is still visible below the last
    // skylight level, so keep several deeper steps as well.
    private static final int[] WATER_DEPTH = {0, 1, 2, 3, 4, 5, 6, 7, 8, 10, 12, 15, 18, 22, 27, DEEP_FLOOR};

    static int waterDepth(int slot) { return WATER_DEPTH[slot >>> 27 & 15]; }

    /** Of all columns with their rim, as they are drawn: the ground (below trees and islands too), its height, and that of the highest thing over it; {@link #NONE}: there is none. */
    private final long[] floors = new long[RIM * RIM];
    private final int[] floorTop = new int[RIM * RIM], highest = new int[RIM * RIM];
    private static final int NONE = Integer.MIN_VALUE;
    /** Of ground below something in the air: how dark it is there ({@link LandColumn#dim}) and one more, 0: nothing is above it. And from which height on downwards. */
    private final byte[] dark = new byte[RIM * RIM];
    private final int[] roof = new int[RIM * RIM];
    /** So bright things are down there: the game's own brightness with 12, 9 and 4 of 15. */
    private static final double[] DIM = {1, .96, .72, .46, .2};

    /**
     * Things in the air, at most one in every column: from where to where each goes, what its sides and its top are, and how high the thing below it is. A column with several
     * floors ({@link LandStack}) has them in several of these. What goes on in the next column is in the same one, so no walls are made between the two.
     */
    private static final class Aloft {
        final int[] top = new int[RIM * RIM], low = new int[RIM * RIM], floor = new int[RIM * RIM];
        final long[] what = new long[RIM * RIM], face = new long[RIM * RIM];
        /** How dark it is below it, and whether something else hangs over it. */
        final byte[] dim = new byte[RIM * RIM];
        final boolean[] under = new boolean[RIM * RIM];
        boolean any;

        void put(int at, int from, int to, int stands, long is, long looks) {
            top[at] = to;
            low[at] = from;
            floor[at] = stands;
            what[at] = is;
            face[at] = looks;
            any = true;
        }

        /** How many blocks it has in common with what goes from {@code from} to {@code to}, in another column. */
        int common(int at, int from, int to) {
            return top[at] == NONE ? 0 : Math.min(top[at], to) - Math.max(low[at], from);
        }
    }

    /** Trees on the ground, what floats, and trees on that. */
    private static final int WOOD = 0, SLABS = 1, GROVES = 4;
    private final Aloft[] aloft = {new Aloft(), new Aloft(), new Aloft(), new Aloft(), new Aloft()};

    /**
     * @param c the columns with a rim of one column of the neighbours around them, 34 by 34, x running fastest, and as many floors below them as there are ({@link LandStack})
     */
    public Mesh mesh(long key, long[] c) {
        int level = LandKey.level(key), cell = 1 << level;
        c = calm(c, level);
        count = 0;
        header(key);
        int[] starts = new int[GROUPS + 1];
        boolean crowns = floors(c, level);
        long[] f = crowns ? floors : c;
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        if (!crowns) for (int i = 0; i < RIM * RIM; i++) highest[i] = floorTop[i] = LandColumn.solid(c[i]) ? height(c[i], level) : NONE;
        for (int z = 0; z < N; z++) {
            for (int x = 0; x < N; x++) {
                int at = (z + 1) * RIM + x + 1;
                long v = f[at];
                boolean solid = LandColumn.solid(v);
                // Leaves that lie on the ground hide it.
                looks[z * N + x] = !solid || crowns && lies(at) ? 0 : look(v, crowns && dark[at] > 0 ? LandPaint.scale(LandColumn.rgb(v), DIM[dark[at]]) : LandColumn.rgb(v));
                int top = heights[z * N + x] = floorTop[at];
                if (!solid) continue;
                high = Math.max(high, highest[at]);
                low = Math.min(low, top);
            }
        }
        if (high == Integer.MIN_VALUE) return new Mesh(key, new int[0], 0, starts, 0, 0, new byte[0]);
        // Real chunks replace the land chunk by chunk, so close pieces have no rectangle across the edge of a chunk.
        int most = level <= LandView.CUT_LEVEL ? 16 >> level : N;
        tops(most, floorTop, cell, 0);
        if (crowns) for (Aloft a : aloft) {
            if (!a.any) continue;
            crowns(a, true, 1);
            tops(most, highest, cell, 0);
        }
        for (int side = 1; side < SIDES; side++) {
            starts[side] = count;
            walls(f, side, most, 0, level);
            if (!crowns) continue;
            for (Aloft a : aloft) if (a.any) crownWalls(c, a, side, most, level, false, false);
            for (Aloft a : aloft) if (a.any) trunks(a, key, side, level);
        }
        starts[DOWN] = count;
        if (crowns) for (Aloft a : aloft) {
            if (!a.any) continue;
            crowns(a, false, .8);
            for (int i = 0; i < N * N; i++) if (heights[i] <= a.floor[(i / N + 1) * RIM + i % N + 1]) looks[i] = 0;
            tops(most, highest, cell, UNDER);
        }
        // Where the neighbour shows another level of detail, a skirt under the rim closes the gap. Elsewhere it is not drawn.
        for (int side = 1; side < SIDES; side++) {
            starts[SKIRTS + side - 1] = count;
            walls(f, side, most, 2 * cell + 2, level);
            if (crowns) for (Aloft a : aloft) if (a.any) crownWalls(c, a, side, most, level, true, true);
        }
        // Beside a real chunk something must stand below the edge of the land: one looks through real water, and real ground is rarely exactly as high.
        for (int side = 1; side < SIDES; side++) {
            starts[BORDERS + side - 1] = count;
            if (level > LandView.CUT_LEVEL) continue;
            borders(f, side, most, level);
            if (crowns) for (Aloft a : aloft) if (a.any) crownWalls(c, a, side, most, level, true, false);
        }
        starts[GROUPS] = count;
        return new Mesh(key, Arrays.copyOf(out, count * 2), count, starts, low, high, Arrays.copyOf(kinds, count));
    }

    // ---- trees, and what floats

    private final int[] dry = new int[RIM * RIM], wet = new int[RIM * RIM];

    /** What the ground below snowy crowns looks like: the snow stays up there. */
    private static final int BARE = 0x4C6450;
    /** Less light comes down there. */
    private static final double SHADOW = .8;

    /** Something that is drawn by itself lies on the ground here and hides it. */
    private boolean lies(int at) {
        for (Aloft a : aloft) if (a.any && a.top[at] != NONE && a.low[at] <= floorTop[at]) return true;
        return false;
    }

    private final int[] last = new int[RIM * RIM];

    /** Takes what is in the air and the ground apart. The ground below a crown looks as it does beside it, and below an island too where nobody knows more. False: there is only ground. */
    private boolean floors(long[] c, int level) {
        int size = RIM * RIM;
        boolean any = c.length > size;
        for (int i = 0; i < size; i++) {
            int at = i;
            while (at + size < c.length && c[at + size] != 0) at += size;
            last[i] = at;
            long v = c[at];
            int kind = LandColumn.kind(v);
            any |= LandColumn.floating(v) || shown(v, level);
            dry[i] = kind == LandColumn.GROUND && !LandColumn.floating(v) ? i : NONE;
            wet[i] = kind == LandColumn.WATER ? i : NONE;
        }
        if (!any) return false;
        spread(dry);
        spread(wet);
        for (Aloft a : aloft) {
            a.any = false;
            Arrays.fill(a.top, NONE);
            Arrays.fill(a.low, NONE);
        }
        for (int i = 0; i < size; i++) {
            long v = c[last[i]];
            boolean floats = LandColumn.floating(v), tree = !floats && shown(v, level);
            dark[i] = 0;
            if (!floats && !tree) {
                floors[i] = v;
                highest[i] = floorTop[i] = LandColumn.solid(v) ? height(v, level) : NONE;
            } else {
                // The ground below it is not known by itself.
                int ground = LandColumn.ground(v);
                long beside = dry[i] == NONE ? 0 : c[last[dry[i]]], f;
                if (wet[i] != NONE && LandColumn.top(c[last[wet[i]]]) == ground) f = c[last[wet[i]]];
                else {
                    int rgb = floats ? LandColumn.rgb(beside == 0 ? v : beside) : beside == 0 ? LandPaint.mix(LandColumn.rgb(v), 0x6B5B3C, .3) : LandColumn.capped(v) && LandPaint.white(LandColumn.rgb(beside)) ? BARE : LandColumn.rgb(beside);
                    f = LandColumn.of(LandColumn.GROUND, ground, ground, floats ? rgb : LandPaint.scale(rgb, SHADOW), LandColumn.light(beside), beside == 0 ? !floats || LandColumn.grassy(v) : LandColumn.grassy(beside));
                    if (LandColumn.seen(v)) f = LandColumn.markSeen(f);
                }
                floors[i] = f;
                highest[i] = floorTop[i] = height(f, level);
            }
            if (tree) crown(aloft[WOOD], i, v, floorTop[i], level);
            if (!floats && last[i] == i) continue;
            // From below to above, because each stands over the next.
            int stands = floorTop[i], used = 0, dim = floats || tree ? 1 : LandColumn.dim(v);
            dark[i] = (byte) (dim + 1);
            roof[i] = Integer.MAX_VALUE;
            long grown = 0;
            for (int at = floats ? last[i] : last[i] - size; at >= 0; at -= size) {
                long s = c[at];
                if (!LandColumn.floating(s)) continue; // it grows on the one below and was drawn with that
                int step = level < 2 ? 1 : 1 << level - 1, top = Math.max(height(s, level), stands + 1), low = Math.max(stands, top - Math.max(step, (LandColumn.thick(s) + step / 2) / step * step));
                grown = at >= size ? c[at - size] : 0;
                if (LandColumn.floating(grown)) grown = 0;
                boolean water = LandColumn.kind(grown) == LandColumn.WATER;
                if (water) top = Math.max(top, height(grown, level));
                int slot = slot(i, low, top, used);
                if (slot < 0) break; // more than anybody could tell apart
                used |= 1 << slot;
                aloft[slot].put(i, low, top, stands, s, water ? grown : s);
                aloft[slot].dim[i] = (byte) (dim + 1);
                aloft[slot].under[i] = at - size >= (grown != 0 ? size : 0);
                roof[i] = Math.min(roof[i], low);
                highest[i] = Math.max(highest[i], top);
                stands = top;
                if (LandColumn.kind(grown) == LandColumn.TREE && shown(grown, level) && aloft[GROVES].top[i] == NONE) crown(aloft[GROVES], i, grown, top, level);
            }
        }
        for (Aloft a : aloft) if (a.any) even(a);
        return true;
    }

    /** A tree of which one sees that there is air below its crown: close by, and wherever one hangs far out over a cliff or a river, which would be a green tower. */
    private static boolean shown(long v, int level) {
        return LandColumn.kind(v) == LandColumn.TREE && (level <= SHAPES || LandColumn.shaped(v) && LandColumn.gap(v) >= OVERHANG);
    }

    private static final int OVERHANG = 14, CROWN = 8;

    private static boolean endless(long v) {
        return LandColumn.shaped(v) && LandColumn.gap(v) >= LandColumn.MOST_GAP;
    }

    private void crown(Aloft to, int i, long v, int floor, int level) {
        int ground = LandColumn.ground(v), top = Math.max(height(v, level), floor + 1), low = ground + (LandColumn.shaped(v) ? LandColumn.gap(v) : LandTree.air(LandSkin.tree(v), top - ground));
        // There may be more air than the number can say: 0.6.3 has stored trees on islands like that, and where wide columns are joined it happens too. It is no green tower.
        if (endless(v)) low = Math.max(low, top - Math.max(CROWN, 1 << level));
        to.put(i, Math.max(floor, Math.min(top - 1, low)), top, floor, v, v);
        highest[i] = Math.max(highest[i], top);
    }

    /** Where what floats is kept: with what it goes on with in the columns before, else in an empty place. -1: there is none. */
    private int slot(int i, int low, int top, int used) {
        int best = -1, most = Integer.MIN_VALUE;
        for (int s = SLABS; s < GROVES; s++) {
            if ((used >> s & 1) != 0) continue;
            int common = Math.max(i % RIM > 0 ? aloft[s].common(i - 1, low, top) : 0, i >= RIM ? aloft[s].common(i - RIM, low, top) : 0);
            if (common > most) {
                most = common;
                best = s;
            }
        }
        return best;
    }

    /**
     * Where the lower side of a crown goes up and down by a single block it is drawn at the lower height: nobody sees the difference, but every step is a wall and an edge
     * no rectangle goes over. The outermost columns stay as they are, because the piece beside this one sees them like that.
     */
    private static void even(Aloft a) {
        int[] top = a.top, low = a.low;
        for (int z = 2; z < RIM - 2; z++) {
            for (int x = 2; x < RIM - 2; x++) {
                int at = z * RIM + x, here = low[at];
                if (top[at] == NONE) continue;
                if (top[at - 1] != NONE && low[at - 1] == here - 1 || top[at + 1] != NONE && low[at + 1] == here - 1
                        || top[at - RIM] != NONE && low[at - RIM] == here - 1 || top[at + RIM] != NONE && low[at + RIM] == here - 1) low[at] = Math.max(a.floor[at], here - 1);
            }
        }
    }

    /** The nearest column that has a number of its own gives it to those around it. */
    private static void spread(int[] from) {
        for (int i = 0; i < from.length; i++) {
            if (i % RIM > 0) from[i] = nearer(i, from[i], from[i - 1]);
            if (i >= RIM) from[i] = nearer(i, from[i], from[i - RIM]);
        }
        for (int i = from.length - 1; i >= 0; i--) {
            if (i % RIM < RIM - 1) from[i] = nearer(i, from[i], from[i + 1]);
            if (i < from.length - RIM) from[i] = nearer(i, from[i], from[i + RIM]);
        }
    }

    private static int nearer(int at, int a, int b) {
        return b == NONE || a != NONE && away(at, a) <= away(at, b) ? a : b;
    }

    private static int away(int a, int b) {
        return Math.abs(a % RIM - b % RIM) + Math.abs(a / RIM - b / RIM);
    }

    /** The crowns as {@link #tops} wants them, at their upper or lower end. */
    private void crowns(Aloft a, boolean upper, double shade) {
        int[] height = upper ? a.top : a.low;
        for (int z = 0; z < N; z++) {
            for (int x = 0; x < N; x++) {
                int at = (z + 1) * RIM + x + 1;
                int look = a.top[at] != NONE ? crown(upper ? a.face[at] : a.what[at], shade, upper) : 0;
                looks[z * N + x] = look != 0 && LandColumn.floating(a.what[at]) && (!upper || a.under[at]) ? dimmed(look, a.dim[at]) : look;
                heights[z * N + x] = height[at];
            }
        }
    }

    /** Snow lies only on top, and there it is snow for a shader pack too. */
    private static int crown(long v, double shade, boolean top) {
        if (LandColumn.floating(v) || LandColumn.kind(v) == LandColumn.WATER) return top ? look(v, LandColumn.rgb(v)) : belly(v);
        int look = look(v, LandPaint.scale(LandColumn.rgb(v), shade));
        return top && LandColumn.capped(v) && LandColumn.light(v) < 14 ? look & ~(15 << 21) | LandKind.SNOW << 21 : look;
    }

    /** The lower side of what floats: earth under grass, stone where it is thick, else what all of it is made of. */
    private static int belly(long v) {
        int light = LandColumn.light(v) << 16;
        if (LandColumn.grassy(v)) return (LandColumn.thick(v) > EARTHEN ? ROCK : SHADED[0]) | light;
        return LandPaint.white(LandColumn.rgb(v)) && LandColumn.drift(v) ? ROCK | light : look(v, LandColumn.rgb(v));
    }

    /** A side of what is in the air. */
    private int side(long v, int drop, int level) {
        return !LandColumn.floating(v) ? crown(v, 1, false) : flank(v, level == 0 && LandColumn.grassy(v) ? Math.min(drop, EARTHEN) : drop, level);
    }

    /**
     * The sides of the crowns. Where two of them touch, only what one has above or below the other is seen.
     *
     * @param covered only what is not seen because the crown beside it covers it: it is needed where another piece or a real chunk stands there
     * @param rim     only along the edge of the piece, else (with {@code covered}) along the edges of all chunks
     */
    private void crownWalls(long[] c, Aloft a, int side, int most, int level, boolean covered, boolean rim) {
        int[] crownTop = a.top, crownLow = a.low, floor = a.floor;
        long[] what = a.what;
        int step = side == 1 ? -RIM : side == 2 ? RIM : side == 3 ? -1 : 1;
        boolean alongX = side <= 2, first = side == 1 || side == 3;
        for (int line = 0; line < N; line++) {
            if (covered && (rim ? line != (first ? 0 : N - 1) : line % most != (first ? 0 : most - 1))) continue;
            boolean above = false, below = false, rock = false;
            for (int i = 0; i < N; i++) {
                int at = alongX ? (line + 1) * RIM + i + 1 : (i + 1) * RIM + line + 1, n = at + step, top = crownTop[at];
                edgeLook[i] = footLook[i] = rockLook[i] = 0;
                if (top == NONE) continue;
                boolean known = LandColumn.known(c[n]);
                int low = known && floorTop[n] != NONE ? Math.max(crownLow[at], floorTop[n]) : crownLow[at], topBeside = crownTop[n], lowBeside = crownLow[n];
                boolean touch = !known || topBeside != NONE && topBeside > low && lowBeside < top;
                edgeTop[i] = top;
                if (covered) {
                    if (!touch) continue;
                    edgeTop[i] = known ? Math.min(top, topBeside) : top;
                    edgeLow[i] = edgeMay[i] = known ? Math.max(low, lowBeside) : low;
                } else if (!touch) {
                    edgeLow[i] = low;
                    edgeMay[i] = low > floor[at] ? low - 1 : low; // nobody sees that it hangs a block lower than it should
                } else {
                    // Inside the crown beside it a wall may go on, nobody sees it there.
                    edgeLow[i] = known ? topBeside : top;
                    edgeMay[i] = known ? Math.max(low, lowBeside) : low;
                    if (known && lowBeside > low) {
                        footLook[i] = LandColumn.floating(what[at]) ? side(what[at], top - crownLow[at], level) : crown(what[at], .9, false);
                        footTop[i] = lowBeside;
                        footLow[i] = low;
                        footMay[i] = low > floor[at] ? low - 1 : low;
                        below = true;
                    }
                }
                edgeLook[i] = side(what[at], edgeTop[i] - edgeLow[i], level);
                int earth = top - EARTHEN;
                if (level == 0 && LandColumn.floating(what[at]) && LandColumn.grassy(what[at]) && crownLow[at] < earth - 1) {
                    // Block by block as on the ground: some earth, and stone below it.
                    int stone = ROCK | LandColumn.light(what[at]) << 16;
                    if (footLook[i] != 0 && footTop[i] <= earth) footLook[i] = stone;
                    if (edgeLow[i] < earth) {
                        rockLook[i] = stone;
                        rockTop[i] = Math.min(edgeTop[i], earth);
                        rockLow[i] = edgeLow[i];
                        rockMay[i] = edgeMay[i];
                        edgeLow[i] = edgeMay[i] = Math.min(edgeTop[i], earth);
                        rock |= rockLow[i] < rockTop[i];
                    }
                }
                above |= edgeLow[i] < edgeTop[i];
            }
            if (above) crownRow(crownTop, edgeLook, edgeTop, edgeLow, edgeMay, side, line, most);
            if (below) crownRow(crownTop, footLook, footTop, footLow, footMay, side, line, most);
            if (rock) crownRow(crownTop, rockLook, rockTop, rockLow, rockMay, side, line, most);
        }
    }

    private final int[] edgeMay = new int[N], footMay = new int[N], rockLook = new int[N], rockTop = new int[N], rockLow = new int[N], rockMay = new int[N];

    /** One line of walls of crowns. Each has to go down to {@code lows} and must not go on below {@code may}. */
    private void crownRow(int[] crownTop, int[] looks, int[] tops, int[] lows, int[] may, int side, int line, int most) {
        for (int i = 0; i < N; i++) {
            int look = looks[i], top = tops[i];
            if (look == 0 || lows[i] >= top) continue;
            int end = Math.min(N, (i / most + 1) * most), w = 1, low = lows[i], least = may[i];
            for (int k = i + 1; k < end && looks[k] == look && tops[k] == top; k++) {
                least = Math.max(least, may[k]);
                if (lows[k] >= top) continue;
                if (Math.min(low, lows[k]) < least) break;
                low = Math.min(low, lows[k]);
                w = k - i + 1;
            }
            wall(i, line, w, side, look, top, top - low, LandSkin.leaves(look >> 25 & 31) ? 0 : run(crownTop, i, line, side, top));
            i += w - 1;
        }
    }

    /** The trunks, from the crown down to the ground. */
    private void trunks(Aloft a, long key, int side, int level) {
        int[] crownTop = a.top, crownLow = a.low;
        long[] c = a.what;
        int step = side == 1 ? -RIM : side == 2 ? RIM : side == 3 ? -1 : 1, cell = 1 << level;
        for (int z = 0; z < N; z++) {
            for (int x = 0; x < N; x++) {
                int at = (z + 1) * RIM + x + 1;
                long v = c[at];
                if (crownTop[at] == NONE || !LandColumn.trunk(v) || endless(v)) continue;
                int top = crownLow[at], drop = Math.min(MOST_DROP, top - a.floor[at]), tree = LandColumn.tree(v);
                if (drop <= 0 || level == 0 && crownTop[at + step] != NONE && LandColumn.trunk(c[at + step]) && crownLow[at + step] >= top) continue;
                int place = 0;
                if (level > 0) {
                    // Where in its column it stands is not known any more, but it is the same place for every piece and in every frame.
                    int thick = tree == LandTree.DARK || LandColumn.top(v) - LandColumn.ground(v) > 16 ? 1 : 0, room = cell - thick;
                    int wx = LandKey.x(key) * N + x, wz = LandKey.z(key) * N + z;
                    place = (int) (LandPaint.random(wx, wz, 11) * room) | (int) (LandPaint.random(wx, wz, 12) * room) << 2 | thick << 4;
                }
                add(x | z << 5 | place << 10 | (drop & 31) << 15 | TRUNK << 20 | LandColumn.light(v) << 23 | tree << 27, pack565(LandPaint.scale(LandTree.BARK[tree], .9)) | upper(top) | side - 1 << 28 | drop >> 5 << 30, LandKind.WOOD);
            }
        }
    }

    private long[] calmed = new long[RIM * RIM];
    /** From this level on. */
    private static final int CALM = 2;

    /**
     * A single column that stands far above all around it, or two of them side by side, is a mast, a lone peak or a mistake: from far away it
     * looks like a thin tower nobody would believe. It is drawn only a little higher than its neighbours. Ridges and wider hills stay.
     */
    private long[] calm(long[] c, int level) {
        // Close by it is what it is: a mast, a spire, a pillar under an arch.
        if (level < CALM) return c;
        if (calmed.length != c.length) calmed = new long[c.length];
        System.arraycopy(c, 0, calmed, 0, c.length);
        int more = Math.max(10, 3 << level >> 1);
        // The columns of the rim are the neighbours' and drawn by them, who see more around them. Here they count as low as they can be drawn there: a wall
        // beside one may go deeper than needed, but no hole is left where the neighbour has lowered it.
        for (int z = 0; z < RIM; z++) {
            for (int x = 0; x < RIM; x++) {
                long v = c[z * RIM + x];
                if (!LandColumn.solid(v) || LandColumn.floating(v) || c.length > RIM * RIM && c[RIM * RIM + z * RIM + x] != 0) continue; // what floats is no tower
                boolean mine = z > 0 && x > 0 && z <= N && x <= N;
                int top = LandColumn.top(v), first = Integer.MIN_VALUE, second = Integer.MIN_VALUE;
                for (int k = 0; k < 9; k++) {
                    int nz = z + k / 3 - 1, nx = x + k % 3 - 1;
                    if (k == 4 || nz < 0 || nx < 0 || nz >= RIM || nx >= RIM) continue;
                    long n = c[nz * RIM + nx];
                    if (!mine && !LandColumn.solid(n)) continue;
                    int t = LandColumn.solid(n) ? LandColumn.top(n) : top; // nobody knows, or the edge of an island
                    if (t > first) {
                        second = first;
                        first = t;
                    } else if (t > second) second = t;
                }
                if (second != Integer.MIN_VALUE && top > second + more) calmed[z * RIM + x] = LandColumn.lowered(v, second + more);
            }
        }
        return calmed;
    }

    /** @param around the heights of all columns with their rim, to see how steep it is. {@code down}: {@link #UNDER} for what looks down */
    private void tops(int most, int[] around, int cell, int down) {
        for (int z = 0; z < N; z++) {
            for (int x = 0; x < N; x++) {
                int look = looks[z * N + x], y = heights[z * N + x];
                if (look == 0) continue;
                int endX = Math.min(N, (x / most + 1) * most), endZ = Math.min(N, (z / most + 1) * most);
                int w = 1, l = 1;
                while (x + w < endX && looks[z * N + x + w] == look && heights[z * N + x + w] == y) w++;
                grow:
                while (z + l < endZ) {
                    for (int i = 0; i < w; i++) if (looks[(z + l) * N + x + i] != look || heights[(z + l) * N + x + i] != y) break grow;
                    l++;
                }
                for (int j = 0; j < l; j++) Arrays.fill(looks, (z + j) * N + x, (z + j) * N + x + w, 0);
                boolean wet = (look >> 21 & 15) == LandKind.WATER;
                add(x | z << 5 | w - 1 << 10 | l - 1 << 15 | (look >> 16 & 15) << 23 | (wet ? SURFACE << 20 | (look >>> 28) << 27 : (look >> 25 & 31) << 27),
                        look & 0xFFFF | upper(y) | (wet ? (look >> 25 & 7) << 29 : down != 0 ? down : slope(around, x, z, w, l, y, cell) << 29), look >> 21 & 15);
                x += w - 1;
            }
        }
    }

    /** Of a rectangle's second number: the height of its upper edge. */
    static int top(int second) {
        return (second >>> 16 & 4095) - 2048;
    }

    /** How far down a wall or a trunk goes. */
    static int drop(int first, int second) {
        return first >>> 15 & 31 | second >>> 30 << 5;
    }

    private static int upper(int y) {
        return Old.clamp(y + 2048, 0, 4095) << 16;
    }

    /**
     * How much of the sides one sees beside a top, for its size: 0 nothing, else n for 0.07 times 2^n. A flat field under snow stays white however far away it is; a white step on a slope
     * does not.
     */
    private static int slope(int[] around, int x, int z, int w, int l, int y, int cell) {
        int sum = 0, most = 6 * cell, at = (z + 1) * RIM + x + 1;
        for (int i = 0; i < w; i++) sum += below(around[at + i - RIM], y, most) + below(around[at + i + l * RIM], y, most);
        for (int i = 0; i < l; i++) sum += below(around[at + i * RIM - 1], y, most) + below(around[at + i * RIM + w], y, most);
        // One looks at two of the four sides, and seldom straight.
        double r = .4 * sum / (w * l * cell);
        return r < .07 ? 0 : Math.min(7, 1 + (int) (Math.log(r / .07) / Math.log(2)));
    }

    private static int below(int beside, int y, int most) {
        return beside == NONE || beside >= y ? 0 : Math.min(most, y - beside);
    }

    /** How far it is from a wall to the next step up, in columns: 0 one, 1 two, 2 up to five, 3 more. */
    private static int run(int[] around, int i, int line, int side, int top) {
        boolean alongX = side <= 2;
        int at = alongX ? (line + 1) * RIM + i + 1 : (i + 1) * RIM + line + 1, back = side == 1 ? RIM : side == 2 ? -RIM : side == 3 ? 1 : -1, room = side == 1 || side == 3 ? N - line : line + 1, n = 1;
        while (n < 6 && n < room && around[at + n * back] == top) n++;
        return n < 3 ? n - 1 : n < 6 ? 2 : 3;
    }

    /** Adds a wall. {@code i}: its place along the line, {@code line}: across. */
    private void wall(int i, int line, int w, int side, int look, int top, int drop, int run) {
        int x = side <= 2 ? i : line, z = side <= 2 ? line : i, kind = look >> 21 & 15, skin = kind == LandKind.WATER ? LandSkin.PLAIN : look >> 25 & 31;
        for (; drop > 0; drop -= MOST_DROP, top -= MOST_DROP) {
            int d = Math.min(MOST_DROP, drop);
            add(x | z << 5 | w - 1 << 10 | (d & 31) << 15 | side << 20 | (look >> 16 & 15) << 23 | skin << 27, look & 0xFFFF | upper(top) | run << 28 | d >> 5 << 30, kind);
        }
    }

    /** Beside nothing at all (the End): islands are thin at their edge. A long wall there would make a pillar of every one of them. */
    static int rim(int level) {
        return Math.max(6, 1 << level);
    }

    /** All walls that look to one side, or ({@code skirt} above 0) only what hangs down so far below the rim. */
    private void walls(long[] c, int side, int most, int skirt, int level) {
        int step = side == 1 ? -RIM : side == 2 ? RIM : side == 3 ? -1 : 1;
        boolean alongX = side <= 2;
        for (int line = 0; line < N; line++) {
            boolean rim = line == (side == 1 || side == 3 ? 0 : N - 1);
            if (skirt > 0 && !rim) continue;
            feet = false;
            for (int i = 0; i < N; i++) {
                int at = alongX ? (line + 1) * RIM + i + 1 : (i + 1) * RIM + line + 1;
                long v = c[at], n = c[at + step];
                edgeLook[i] = footLook[i] = 0;
                footTop[i] = NO_FOOT;
                if (!LandColumn.solid(v)) continue;
                int top = height(v, level), down = LandColumn.solid(n) ? height(n, level) : LandColumn.known(n) ? top - rim(level) : top;
                if (LandColumn.kind(n) == LandColumn.WATER && down < top) down -= DEEP_FLOOR;
                if (skirt > 0) {
                    top = Math.min(top, down);
                    if (LandColumn.kind(v) == LandColumn.WATER) {
                        // Seen through the clear water of a real chunk beside it: the ground, as deep as it is there, and never the colour of water.
                        // The surface lies a little lower than a block, and nothing may look out of it.
                        edgeTop[i] = top - 1;
                        edgeLow[i] = top - 1 - Math.min(255, skirt);
                        edgeLook[i] = 1 << 31 | LandColumn.light(v) << 16 | LandColumn.bed(v) << 4 | light(Math.max(1, LandColumn.top(v) - LandColumn.ground(v)));
                        continue;
                    }
                    down = top - skirt;
                }
                edgeTop[i] = top;
                edgeLow[i] = down;
                if (skirt > 0) {
                    edgeLook[i] = plain(v);
                    continue;
                }
                int drop = top - down;
                if (LandColumn.kind(v) == LandColumn.TREE) {
                    edgeLook[i] = look(v, LandColumn.rgb(v));
                    edgeThick[i] = thick(v);
                    // Under a crown on a steep slope comes the ground, not a pillar of leaves.
                    int crown = Math.max(3, LandColumn.top(v) - LandColumn.ground(v)) + (1 << level) / 2;
                    if (drop > crown) foot(i, top - crown, down, SHADED[stone(drop - crown, level, LandColumn.seen(v))] | LandColumn.light(v) << 16);
                } else if (level == 0 && LandColumn.grassy(v) && LandColumn.seen(v) && LandColumn.seen(n)) {
                    // Real heights, block by block: a wall that goes deeper than the earth shows both. High ones have ledges with more of it.
                    int earth = EARTHEN + Math.max(0, drop - 2 * EARTHEN) / 4;
                    edgeLook[i] = flank(v, Math.min(drop, EARTHEN), 0);
                    if (drop > earth + 1) foot(i, top - earth, down, ROCK | LandColumn.light(v) << 16);
                } else edgeLook[i] = flank(v, drop, level);
                if (aloft[SLABS].any | aloft[SLABS + 1].any | aloft[SLABS + 2].any && LandColumn.kind(v) == LandColumn.GROUND && dark[at + step] > 1 && roof[at + step] > down) {
                    // Into an overhang or a cave: bare, and as dark as it is in there.
                    int look = LandColumn.grassy(v) ? SHADED[stone(drop, level, LandColumn.seen(v))] | LandColumn.light(v) << 16 : LandPaint.white(LandColumn.rgb(v)) ? ROCK | LandColumn.light(v) << 16 : look(v, LandColumn.rgb(v));
                    look = dimmed(look, dark[at + step]);
                    if (roof[at + step] < top) {
                        edgeLook[i] = flank(v, top - roof[at + step], level);
                        foot(i, roof[at + step], down, look);
                    } else {
                        edgeLook[i] = look;
                        edgeLow[i] = down;
                        footLook[i] = 0;
                        footTop[i] = NO_FOOT;
                    }
                }
            }
            if (skirt > 0) calm(c, side, line, level);
            row(edgeLook, edgeTop, edgeLow, footTop, side, line, most, floorTop);
            if (feet) row(footLook, footTop, footLow, footTop, side, line, most, null);
        }
    }

    private final int[] edgeThick = new int[N];

    /** How far down from the top of a pillar the leaves go: 0 to the ground, 1 four blocks, 2 six, 3 ten. The numbers are in land.vsh too. */
    static int thick(long v) {
        int height = LandColumn.top(v) - LandColumn.ground(v), gap = LandColumn.gap(v), leaves = gap > 0 ? height - gap : height - LandTree.air(LandSkin.tree(v), height);
        return height < 4 || leaves >= height ? 0 : leaves < 5 ? 1 : leaves < 8 ? 2 : 3;
    }

    /** The wall over this column ends at {@code top}, below it stands one of another look. */
    private void foot(int i, int top, int low, int look) {
        feet = true;
        edgeLow[i] = footTop[i] = top;
        footLow[i] = low;
        footLook[i] = look;
    }

    /** One line of walls that look to the same side: those of equal height and look are joined, if what stands below them begins at the same height. */
    private void row(int[] looks, int[] tops, int[] lows, int[] feet, int side, int line, int most, int[] around) {
        boolean alongX = side <= 2;
        for (int i = 0; i < N; i++) {
            int look = looks[i], top = tops[i];
            if (look == 0 || lows[i] >= top) continue;
            // A wall may go on where none is needed, and deeper than needed: there it stands inside the ground, where nobody sees it.
            int end = Math.min(N, (i / most + 1) * most), w = 1, low = lows[i];
            for (int k = i + 1; k < end && looks[k] == look && tops[k] == top && feet[k] == feet[i]; k++) {
                if (lows[k] >= top) continue;
                w = k - i + 1;
                low = Math.min(low, lows[k]);
            }
            int drop = top - low, x = alongX ? i : line, z = alongX ? line : i;
            if (look < 0) below(x | z << 5 | w - 1 << 10, look, side, top, drop, LandKind.WATER);
            else wall(i, line, w, side, look, top, drop, around == null ? 0 : LandSkin.leaves(look >> 25 & 31) ? edgeThick[i] : run(around, i, line, side, top));
            i += w - 1;
        }
    }

    /** Walls below the edges of all chunks to one side: under water and under trees that are pillars down to the ground, elsewhere a little below the lower of the two. */
    private void borders(long[] c, int side, int most, int level) {
        int step = side == 1 ? -RIM : side == 2 ? RIM : side == 3 ? -1 : 1, first = side == 1 || side == 3 ? 0 : most - 1, skirt = 2 * (1 << level) + 2;
        boolean alongX = side <= 2;
        for (int line = first; line < N; line += most) {
            for (int i = 0; i < N; i++) {
                int at = alongX ? (line + 1) * RIM + i + 1 : (i + 1) * RIM + line + 1;
                long v = c[at], n = c[at + step];
                edgeLook[i] = 0;
                if (!LandColumn.solid(v)) continue;
                int top = height(v, level), beside = LandColumn.solid(n) ? height(n, level) : top;
                boolean wet = LandColumn.kind(v) == LandColumn.WATER, wetBeside = LandColumn.kind(n) == LandColumn.WATER;
                if (wet && LandColumn.solid(n) && !wetBeside && beside >= top) continue; // the shore hides it
                edgeWet[i] = wet;
                if (wet || wetBeside) {
                    long water = wet ? v : n;
                    int from = Math.min(top, LandColumn.top(water)), deep = Math.max(1, LandColumn.top(water) - LandColumn.ground(water));
                    edgeTop[i] = from;
                    // the ground of a real chunk may lie deeper than the land thinks
                    edgeLow[i] = Math.max(from - 255, LandColumn.top(water) - deep - 24);
                    edgeLook[i] = 1 << 31 | LandColumn.light(v) << 16 | (wet ? LandColumn.bed(v) : LandPaint.bed(bare(v, false))) << 4 | light(wet ? deep : deep / 2 + 1);
                } else {
                    edgeTop[i] = Math.min(top, beside);
                    edgeLow[i] = (LandColumn.kind(v) == LandColumn.TREE ? Math.min(edgeTop[i], LandColumn.ground(v)) : edgeTop[i]) - skirt;
                    edgeLook[i] = plain(v);
                }
            }
            calm(c, side, line, level);
            for (int i = 0; i < N; i++) {
                int look = edgeLook[i], top = edgeTop[i];
                if (look == 0 || edgeLow[i] >= top) continue;
                int end = Math.min(N, (i / most + 1) * most), w = 1, low = edgeLow[i];
                while (i + w < end && edgeLook[i + w] == look && edgeTop[i + w] == top && edgeWet[i + w] == edgeWet[i]) low = Math.min(low, edgeLow[i + w++]);
                int drop = top - low, x = alongX ? i : line, z = alongX ? line : i;
                if (look < 0) below(x | z << 5 | w - 1 << 10, look, side, top, drop, edgeWet[i] ? LandKind.WATER : LandKind.SAND);
                else wall(i, line, w, side, look, top, drop, 0);
                i += w - 1;
            }
        }
    }

    /** Points along an edge where the water around is measured, and for how many columns to both sides. Between two of them it goes over evenly. */
    private static final int SPAN = 8, POINTS = N / SPAN + 1;
    private final float[] around = new float[POINTS * 10];
    private final float[] shares = new float[8];

    /**
     * Whoever looks through the water at a wall would see the ground far behind it. With the light and the ground of its own column each, a wall is a row of light and
     * dark bars from the ground up to the surface. So it takes both from the water around it, and they change so slowly along the edge that no step is seen: how deep the
     * water is in quarters of a block, and of two kinds of ground how much there is of the second. The two columns at the end of a piece are in the next one as well,
     * so the edge goes on there with the same.
     */
    private void calm(long[] c, int side, int line, int level) {
        int reach = Math.max(1, 6 >> level), edge = side == 1 || side == 3 ? line : line + 1;
        boolean alongX = side <= 2, any = false;
        for (int i = 0; i < N && !any; i++) any = edgeLook[i] < 0;
        if (!any) return;
        Arrays.fill(around, 0);
        for (int p = 0; p < POINTS; p++) {
            int from = p == 0 ? -1 : p == POINTS - 1 ? N - 1 : p * SPAN - SPAN + 1, to = p == 0 ? 0 : p == POINTS - 1 ? N : p * SPAN + SPAN - 2, at = p * 10;
            for (int b = Math.max(-1, edge - reach); b < Math.min(N + 1, edge + reach); b++) {
                for (int a = from; a <= to; a++) {
                    long v = c[alongX ? (b + 1) * RIM + a + 1 : (a + 1) * RIM + b + 1];
                    if (LandColumn.kind(v) != LandColumn.WATER) continue;
                    float weight = (reach + 1 - Math.abs(b + .5f - edge)) * (SPAN - Math.abs(a + .5f - p * SPAN));
                    around[at + 8] += weight;
                    around[at + 9] += weight * rip.antimatter.early.Old.clamp(LandColumn.top(v) - LandColumn.ground(v), 1, DEEP);
                    around[at + LandColumn.bed(v)] += weight;
                }
            }
            float all = around[at + 8];
            if (all > 0) for (int k = 0; k < 10; k++) around[at + k] /= all; // what is at 8 is now 1, and 0 where there is no water
        }
        for (int i = 0; i < N; i++) {
            if (edgeLook[i] >= 0) continue;
            int low = i / SPAN * 10, high = low + 10;
            float far = (i % SPAN + .5f) / SPAN, near = (1 - far) * around[low + 8];
            far *= around[high + 8];
            float all = near + far;
            boolean water = LandColumn.kind(c[alongX ? (line + 1) * RIM + i + 1 : (i + 1) * RIM + line + 1]) == LandColumn.WATER;
            float deep = all == 0 ? edgeLook[i] & 15 : (near * around[low + 9] + far * around[high + 9]) / all;
            if (!water) { // land that stands in the water: its own ground, lit half way down
                edgeLook[i] |= Math.round((all == 0 ? deep : deep / 2 + 1) * 4) << 8;
                continue;
            }
            int most = 0, next = 0;
            for (int b = 0; b < 8; b++) shares[b] = all == 0 ? 0 : (near * around[low + b] + far * around[high + b]) / all;
            for (int b = 1; b < 8; b++) if (shares[b] > shares[most]) most = b;
            for (int b = 0; b < 8; b++) if (b != most && (next == most || shares[b] > shares[next])) next = b;
            if (all == 0) most = next = edgeLook[i] >> 4 & 7;
            int second = shares[most] <= 0 ? 0 : Math.round(14 * shares[next] / (shares[most] + shares[next]));
            edgeLook[i] = edgeLook[i] & ~(7 << 4) | most << 4 | Math.round(deep * 4) << 8 | second << 20 | (second == 0 ? 0 : next << 24);
        }
    }

    /**
     * Ground below the surface of water. Bits 8 to 13 of the second number: how deep the water is around there, in quarters of a block. Bits 29 to 31 what lies under it, and
     * bits 17 to 19 of the first number what else does, of which there are so many fourteenths: bits 14, 15 and 28 of the second. {@code kind}: water, or land that stands beside water.
     */
    private void below(int place, int look, int side, int top, int drop, int kind) {
        int second = look >> 20 & 7;
        add(place | (look >> 16 & 15) << 23 | side - 1 << 15 | (look >> 24 & 7) << 17 | BELOW << 20 | (look & 15) << 27,
                Math.min(255, drop) | (look >> 8 & 63) << 8 | (second & 3) << 14 | upper(top) | second >> 2 << 28 | (look >> 4 & 7) << 29, kind);
    }

    /** Nearest depth step. Adjacent columns in the same step can share a quad. */
    static int light(int deep) {
        if (deep <= 8) return Math.max(1, deep);
        return deep < 11 ? 9 : deep < 14 ? 10 : deep < 17 ? 11 : deep < 20 ? 12
                : deep < 25 ? 13 : deep < 30 ? 14 : DEEP;
    }

    /**
     * A column's height as it is drawn. Columns of four blocks and more are looked at from so far away that a step of one block is less
     * than a pixel, but every step is a wall and an edge no rectangle goes over. So there the heights go in steps of half a column's width.
     */
    static int height(long v, int level) {
        int top = LandColumn.top(v);
        if (level < 2 || LandColumn.kind(v) == LandColumn.WATER) return top;
        int step = 1 << level - 1;
        return Math.floorDiv(top + step / 2, step) * step;
    }

    /**
     * How much of the sides of grass is earth. On a gentle slope, one step a column, grass stands before the steps and hides most of it; a
     * steep side is bare. Compared with the real land in six biomes (29 December): one share for both was too brown in the plains and too green at cliffs.
     * Nothing stands before the steps in the snow, there every side is bare.
     */
    static final double GENTLE = .3, STEEP = .8;
    private static final int EARTHY = 0x866043, STONY = 0x7E7E7E, ICY = 0x8DB4FA;
    /** So many blocks of earth lie on the stone, in every biome that has any. */
    static final int EARTHEN = 4;
    /** Walls of nothing but stone, and what stands below crowns, by quarters of stone. */
    private static final int ROCK = LandSkin.STONE << 25 | LandKind.STONE << 21 | 1 << 20 | pack565(STONY);
    private static final int[] SHADED = new int[4];

    static {
        for (int q = 0; q < 4; q++) SHADED[q] = (q > 1 ? LandSkin.STONE : LandSkin.EARTH) << 25 | (q > 1 ? LandKind.STONE : LandKind.DIRT) << 21 | 1 << 20 | pack565(LandPaint.mix(0x6B5B3C, 0x6A6A68, q / 4.));
    }

    /**
     * How much of a side is stone, in quarters, by how steep it is. The first blocks are earth, what lies deeper is stone; but a column
     * stands for many blocks, and the real land there has ledges and high steps. So this is counted: the
     * bare faces in two real worlds, 3.5 million columns, earth against stone, by the slope that is left of them between cells of 1, 2, 4 and up to 64 blocks. The
     * numbers are tenths of a block down for one along, from where on one, two and three quarters come closest. Even the highest cliffs keep a quarter of earth.
     */
    private static final int[][] STONES = {{45, 75, 200}, {30, 50, 110}, {20, 37, 70}, {14, 29, 55}, {10, 23, 36}, {8, 17, 26}, {6, 14, 22}};

    /** {@code seen}: real heights. Computed ones far away go in straight slopes between places twice as wide as a column (LandSeed). */
    static int stone(int drop, int level, boolean seen) {
        int[] from = STONES[Math.min(STONES.length - 1, seen || level <= 3 ? level : level + 1)];
        long slope = 10L * drop;
        return slope >= (long) from[2] << level ? 3 : slope >= (long) from[1] << level ? 2 : slope >= (long) from[0] << level ? 1 : 0;
    }

    /** The game darkens the inner edge of every step, which shows most where all is white. Compared with a real mountain (126 to 132 of 255; 138 to 144 without this). */
    private static final double SHADE = .87;
    /** From which slope on (tenths, as above) the sides of whole blocks of snow show less than all, three quarters and a half of white. A quarter stays: ledges. */
    private static final int[][] SNOWS = {{15, 25, 50}, {12, 19, 33}, {9, 16, 29}, {3, 14, 29}, {0, 11, 19}, {0, 6, 16}, {0, 3, 12}};

    static int snow(int drop, int level, boolean seen) {
        int[] from = SNOWS[Math.min(SNOWS.length - 1, seen || level <= 3 ? level : level + 1)];
        long slope = 10L * drop;
        return slope >= (long) from[2] << level ? 1 : slope >= (long) from[1] << level ? 2 : slope >= (long) from[0] << level ? 3 : 4;
    }

    /** The colour of a side of earth, or of what else the column is made of, where no stone and no blocks of snow show. */
    private static int bare(long v, boolean steep) {
        int rgb = LandColumn.rgb(v);
        if (LandColumn.kind(v) == LandColumn.WATER) return LandPaint.scale(rgb, .6);
        boolean snow = LandPaint.white(rgb);
        if (snow && LandColumn.drift(v)) return LandPaint.scale(rgb, SHADE);
        if (snow && LandColumn.icy(v)) return LandPaint.mix(rgb, ICY, STEEP);
        if (LandColumn.grassy(v)) return LandPaint.mix(rgb, EARTHY, steep || snow ? STEEP : GENTLE);
        // Snow on a mountain: the steeper, the more stone looks out.
        return snow ? LandPaint.mix(rgb, STONY, steep ? STEEP : GENTLE) : rgb;
    }

    /** The last side: the next column mostly looks the same. */
    private long lastPaint;
    private int lastShares = -1, lastLook;

    /** What a side looks like that goes down so far. Few colours, so sides join. */
    private int flank(long v, int drop, int level) {
        if (LandColumn.kind(v) == LandColumn.WATER) return look(v, bare(v, false)); // depends on how deep it is
        boolean seen = LandColumn.seen(v), drift = LandColumn.drift(v);
        int stone = LandColumn.grassy(v) ? stone(drop, level, seen) : 0, snow = drift ? snow(drop, level, seen) : 0, shares = snow << 3 | stone << 1 | (drop > 1 << level ? 1 : 0);
        long paint = LandColumn.paint(v);
        if (paint == lastPaint && shares == lastShares) return lastLook;
        lastPaint = paint;
        lastShares = shares;
        return lastLook = flank(v, (shares & 1) != 0, stone, snow, drift);
    }

    private static int dimmed(int look, int dark) {
        if (dark == 0) return look;
        double by = DIM[dark];
        return look & ~0xFFFF | (int) ((look >> 11 & 31) * by + .5) << 11 | (int) ((look >> 5 & 63) * by + .5) << 5 | (int) ((look & 31) * by + .5);
    }

    /** A side of which nobody knows how deep it goes. */
    private static int plain(long v) {
        return LandColumn.kind(v) == LandColumn.GROUND ? flank(v, false, 0, LandColumn.drift(v) ? 4 : 0, LandColumn.drift(v)) : look(v, bare(v, false));
    }

    private static int flank(long v, boolean steep, int stone, int snow, boolean drift) {
        boolean grassy = LandColumn.grassy(v), icy = LandColumn.icy(v), white = LandPaint.white(LandColumn.rgb(v));
        int skin = white ? icy ? LandSkin.SNOW_ICE : snow > 2 ? LandSkin.SNOW : grassy ? LandSkin.SNOW_EARTH : LandSkin.SNOW_STONE
                : grassy ? stone > 1 ? LandSkin.ROCKY : stone > 0 ? LandSkin.STEEP : steep ? LandSkin.CUT : LandSkin.GRASS : LandSkin.of(v);
        int rgb, kind = stone > 1 || white && !grassy && !icy ? LandKind.STONE : white && !icy ? LandKind.DIRT : LandKind.of(v);
        if (drift && white) {
            rgb = LandPaint.mix(icy ? ICY : grassy ? LandPaint.mix(EARTHY, STONY, stone / 4.) : STONY, LandPaint.scale(LandColumn.rgb(v), SHADE), snow / 4.);
            if (snow > 2) kind = LandKind.SNOW;
        } else if (LandSkin.grown(skin)) rgb = LandColumn.rgb(v); // how much of it is earth follows from the skin (LandSkin.wall)
        else {
            rgb = bare(v, steep);
            if (stone > 0) rgb = LandPaint.mix(rgb, STONY, stone / 4.);
        }
        return skin << 25 | (LandColumn.light(v) >= 14 ? LandKind.of(v) : kind) << 21 | 1 << 20 | LandColumn.light(v) << 16 | pack565(rgb);
    }

    private void header(long key) {
        int x = LandKey.x(key), z = LandKey.z(key);
        first = x & 0x1FFFFF | z << 21;
        second = z >> 11 & 0x3FF | LandKey.level(key) << 10;
    }

    /** All that must be equal for two columns to share a rectangle: colour, light, a bit that says there is one, the kind, what it looks like, and of water what lies under it and how deep. */
    private static int look(long v, int rgb) {
        if (LandColumn.kind(v) == LandColumn.GROUND && LandPaint.frozen(LandColumn.rgb(v))) rgb = LandPaint.onWater(rgb);
        int look = LandKind.of(v) << 21 | 1 << 20 | LandColumn.light(v) << 16 | pack565(rgb);
        return LandColumn.kind(v) != LandColumn.WATER ? look | LandSkin.of(v) << 25 : look | LandColumn.bed(v) << 25 | light(LandColumn.top(v) - LandColumn.ground(v)) << 28;
    }

    private void add(int a, int b, int kind) {
        if (count % PAGE == 0) put(first, second, 0);
        put(a, b, kind);
    }

    private void put(int a, int b, int kind) {
        if (count * 2 == out.length) {
            out = Arrays.copyOf(out, out.length * 2);
            kinds = Arrays.copyOf(kinds, out.length / 2);
        }
        kinds[count] = (byte) kind;
        out[count * 2] = a;
        out[count * 2 + 1] = b;
        count++;
    }

    static int pack565(int rgb) {
        int r = Math.min(31, (rgb >> 16 & 255) * 31 + 127 >> 8), g = Math.min(63, (rgb >> 8 & 255) * 63 + 127 >> 8), b = Math.min(31, (rgb & 255) * 31 + 127 >> 8);
        return r << 11 | g << 5 | b;
    }
}
