package rip.antimatter.land;

import rip.antimatter.early.Old;

import java.util.Arrays;

/**
 * Chooses the pieces of distant land for one place of the eye. A piece is split into four finer ones while its columns
 * would be wider on the screen than wanted. A coarse piece stays on the screen until all four that replace it are
 * there, so the land never has holes while it is refined, and the horizon stands after a handful of pieces.
 */
public final class LandView {
    /** Pieces up to this level can be cut out chunk by chunk (LandMesher), so only they lie near the real chunks. */
    public static final int CUT_LEVEL = 2;
    private static final int MOST = 1 << 15;

    public interface Pieces {
        /** On the graphics card, or known to be empty. */
        boolean ready(long key);

        /** The lowest and highest place of one that is ready. */
        int low(long key);

        int high(long key);
    }

    /**
     * @param reach  distance in blocks from which on a column one block wide is as small as wanted
     * @param range  how far the land goes
     * @param near   how far the real chunks go
     * @param finest the finest level of this computer
     */
    public static final class Eye {
        private final double x;
        private final double y;
        private final double z;
        private final double lookX;
        private final double lookZ;
        private final double reach;
        private final int range;
        private final int near;
        private final int finest;
        /** The part of the picture that is looked at closely, or null. */
        private final LandScope scope;

        Eye(double x, double y, double z, double lookX, double lookZ, double reach, int range, int near, int finest, LandScope scope) {
            this.scope = scope;
            this.x = x;
            this.y = y;
            this.z = z;
            this.lookX = lookX;
            this.lookZ = lookZ;
            this.reach = reach;
            this.range = range;
            this.near = near;
            this.finest = finest;
        }

        public double x() { return x; }
        public double y() { return y; }
        public double z() { return z; }
        public double lookX() { return lookX; }
        public double lookZ() { return lookZ; }
        public double reach() { return reach; }
        public int range() { return range; }
        public int near() { return near; }
        public int finest() { return finest; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Eye)) return false;
            Eye that = (Eye) value;
            return java.util.Objects.equals(this.x, that.x)
                    && java.util.Objects.equals(this.y, that.y)
                    && java.util.Objects.equals(this.z, that.z)
                    && java.util.Objects.equals(this.lookX, that.lookX)
                    && java.util.Objects.equals(this.lookZ, that.lookZ)
                    && java.util.Objects.equals(this.reach, that.reach)
                    && this.range == that.range
                    && this.near == that.near
                    && this.finest == that.finest;
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.x, this.y, this.z, this.lookX, this.lookZ, this.reach, this.range, this.near, this.finest);
        }

    }

    /** What to draw, near to far, and what is missing, most urgent first. */
    public static final class Choice {
        private final long[] draw;
        private final long[] missing;
        private final int wanted;

        public Choice(long[] draw, long[] missing, int wanted) {
            this.draw = draw;
            this.missing = missing;
            this.wanted = wanted;
        }

        public long[] draw() { return draw; }
        public long[] missing() { return missing; }
        public int wanted() { return wanted; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Choice)) return false;
            Choice that = (Choice) value;
            return java.util.Objects.equals(this.draw, that.draw)
                    && java.util.Objects.equals(this.missing, that.missing)
                    && this.wanted == that.wanted;
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.draw, this.missing, this.wanted);
        }

        public static final Choice NOTHING = new Choice(new long[0], new long[0], 0);
    }

    private final Pieces pieces;
    private final Eye eye;
    private long[] draw = new long[2048], missing = new long[2048];
    private double[] urgency = new double[2048];
    private int drawn, lacking, wanted;
    private final LandScope scope;
    /** How wide a column may be on the screen where one looks closely, and how many pieces there are more for it. */
    private double columns;
    private int closer;

    private LandView(Pieces pieces, Eye eye) {
        this.pieces = pieces;
        this.eye = eye;
        scope = eye.scope;
    }

    public static Choice choose(Eye eye, Pieces pieces) {
        LandScope s = eye.scope;
        LandView v = choose(eye, pieces, s == null ? 0 : s.columns);
        while (s != null && v.closer > s.most && v.columns < LandScope.BLUNT) v = choose(eye, pieces, s.columns = v.columns * 1.2);
        return new Choice(v.nearFirst(), v.urgentFirst(), v.wanted);
    }

    private static LandView choose(Eye eye, Pieces pieces, double columns) {
        LandView v = new LandView(pieces, eye);
        v.columns = columns;
        int top = topLevel(eye.range), width = LandKey.width(top);
        int x0 = floor((eye.x - eye.range) / width), x1 = floor((eye.x + eye.range) / width);
        int z0 = floor((eye.z - eye.range) / width), z1 = floor((eye.z + eye.range) / width);
        for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) v.visit(top, top, x, z, 0, 256);
        return v;
    }

    /** About four of the coarsest pieces from the eye to the edge. */
    static int topLevel(int range) {
        int level = 0;
        while (level < LandKey.TOP_LEVEL && LandKey.width(level) * 4 < range) level++;
        return level;
    }

    /** True when the piece's area is covered by what was added to the list. */
    private boolean visit(int top, int level, int x, int z, double low, double high) {
        double d = distance(level, x, z);
        double flat = flatDistance(level, x, z);
        if (flat > eye.range) return true;
        long key = LandKey.of(level, x, z);
        boolean ready = pieces.ready(key);
        wanted++;
        if (scope != null && ready) {
            low = pieces.low(key);
            high = pieces.high(key);
        }
        boolean close = scope != null && closely(level, x, z, low, high);
        // First the coarsest ones, so there is land everywhere. Then what stands at the edge of the real chunks: only pieces that can be cut
        // chunk by chunk meet them without a gap.
        if (!ready) {
            // After a teleport, build the floor under the eye before the horizon.
            // Within each ring prefer the closest pieces, regardless of map quadrant.
            double priority;
            if (level == CUT_LEVEL && flat <= 48) priority = 3e9 - flat * 1e6;
            else if (level == top) priority = 2e9 / (1 + flat / LandKey.width(top));
            else if (level < CUT_LEVEL && flat <= 32) priority = 1e7 / (1 + flat);
            else priority = (1 << level) / Math.max(8, d) * (close ? 8 * middle(level, x, z, low, high) : ahead(level, x, z) ? 4 : 1)
                        * (level == CUT_LEVEL && flat <= eye.near ? 1000 : 1);
            lack(key, priority);
        }
        boolean usual = splits(level, d) || level > CUT_LEVEL && flat <= eye.near;
        // Step by step: only what is there and in view gets finer, so nothing is made for the far side of the world.
        if (usual || close && ready && level > 0 && wide(level, x, z, low, high)) {
            if (!usual) closer += 4;
            int mark = drawn;
            boolean all = true;
            for (int i = 0; i < 4; i++) all &= visit(top, level - 1, x * 2 + (i & 1), z * 2 + (i >> 1), low, high);
            if (all || !ready) return all;
            drawn = mark;
            show(key);
            return true;
        }
        if (ready) {
            show(key);
            return true;
        }
        return finer(level, key);
    }

    /** The eye has moved away, or the land gets coarser: finer pieces are still there. Whatever is there is shown, a hole would be worse. */
    private boolean finer(int level, long key) {
        if (level <= (scope != null ? 0 : eye.finest)) return false;
        boolean all = true;
        for (int i = 0; i < 4; i++) {
            long child = LandKey.child(key, i);
            if (pieces.ready(child)) show(child);
            else all &= finer(level - 1, child);
        }
        return all;
    }

    /**
     * How far columns of half this level's width go, in reaches. If columns grew exactly with the distance, all land would look equally
     * coarse. They grow slower at first and faster later: land right behind the real chunks is one and a half times as fine, the
     * horizon coarser, and the number of columns stays about the same.
     * <p>Every level ends six percent nearer than it did before the woods had their trees everywhere: the number of rectangles goes
     * with the square of that, and the trees had brought an eighth more of them.
     */
    private static final double[] FAR = new double[LandKey.TOP_LEVEL + 1];

    static {
        for (int level = 0; level < FAR.length; level++) FAR[level] = .94 * Math.pow(2, .74 * level + .91);
    }

    private boolean splits(int level, double d) {
        return level > eye.finest && d < eye.reach * FAR[level] / flat(d);
    }

    /**
     * Ground seen under a flat angle is pressed together to lines: columns may be up to two and a half times as wide there, and only
     * the outline of hills would tell.
     */
    private double flat(double d) {
        double height = Math.max(32, Math.abs(eye.y - 64));
        return Old.clamp(1 + (d / height - 12) / 40, 1, 2.5);
    }

    /** In the part of the picture that is looked at closely, and not under real chunks. */
    private boolean closely(int level, int x, int z, double low, double high) {
        double width = LandKey.width(level), x0 = x * width - eye.x, z0 = z * width - eye.z;
        if (Math.hypot(Math.max(Math.abs(x0), Math.abs(x0 + width)), Math.max(Math.abs(z0), Math.abs(z0 + width))) < eye.near - 32) return false;
        return scope.sees(x0, low - eye.y, z0, (int) width, high - eye.y);
    }

    private boolean wide(int level, int x, int z, double low, double high) {
        double flat = flatDistance(level, x, z), up = Math.max(0, Math.max(low - eye.y, eye.y - high));
        return (1 << level) * scope.perBlock > columns * Math.sqrt(flat * flat + up * up);
    }

    private double middle(int level, int x, int z, double low, double high) {
        double width = LandKey.width(level);
        return scope.middle((x + .5) * width - eye.x, Old.clamp(eye.y, low, high) - eye.y, (z + .5) * width - eye.z);
    }

    private double distance(int level, int x, int z) {
        double width = LandKey.width(level), dx = outside(eye.x, x * width, width), dz = outside(eye.z, z * width, width);
        // From high above everything is far away. Up to the height of mountains the height does not count.
        double dy = Math.max(0, eye.y - 200);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** How far the land goes does not depend on the height of the eye. */
    private double flatDistance(int level, int x, int z) {
        double width = LandKey.width(level);
        return Math.hypot(outside(eye.x, x * width, width), outside(eye.z, z * width, width));
    }

    private static double outside(double at, double from, double width) {
        return at < from ? from - at : at > from + width ? at - from - width : 0;
    }

    /** Roughly in front of the eye. */
    private boolean ahead(int level, int x, int z) {
        double width = LandKey.width(level), dx = (x + .5) * width - eye.x, dz = (z + .5) * width - eye.z;
        return dx * eye.lookX + dz * eye.lookZ > .5 * Math.sqrt(dx * dx + dz * dz) - width;
    }

    private void show(long key) {
        if (drawn == draw.length) draw = Arrays.copyOf(draw, drawn * 2);
        draw[drawn++] = key;
    }

    private void lack(long key, double how) {
        if (lacking == MOST) return;
        if (lacking == missing.length) {
            missing = Arrays.copyOf(missing, lacking * 2);
            urgency = Arrays.copyOf(urgency, lacking * 2);
        }
        missing[lacking] = key;
        urgency[lacking++] = how;
    }

    private long[] nearFirst() {
        double[] far = new double[drawn];
        for (int i = 0; i < drawn; i++) far[i] = distance(LandKey.level(draw[i]), LandKey.x(draw[i]), LandKey.z(draw[i]));
        return sorted(draw, far, drawn);
    }

    private long[] urgentFirst() {
        for (int i = 0; i < lacking; i++) urgency[i] = -urgency[i];
        return sorted(missing, urgency, lacking);
    }

    private static long[] sorted(long[] keys, double[] by, int count) {
        long[] order = new long[count], out = new long[count];
        for (int i = 0; i < count; i++) {
            int bits = Float.floatToIntBits((float) by[i]);
            order[i] = (long) (bits < 0 ? ~(bits & Integer.MAX_VALUE) : bits) << 32 | i;
        }
        Arrays.sort(order);
        for (int i = 0; i < count; i++) out[i] = keys[(int) order[i]];
        return out;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }
}
