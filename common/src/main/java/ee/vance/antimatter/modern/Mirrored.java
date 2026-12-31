package ee.vance.antimatter.modern;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;

/**
 * A set that keeps a second one with the same content for a worker, without copying it each time: what changed since the
 * last hand-over is noted down and done to the second one as well, right before it is handed over again. Nobody may
 * still read it then. The section graph clones its sets of empty sections and loaded chunks whenever the camera has moved
 * eight blocks: a quarter to two megabytes each time, on the thread that draws, in arrays so large that the garbage
 * collector gets fresh memory for them (5 to 10 ms in one frame).
 */
public final class Mirrored extends LongOpenHashSet {
    /** Changes since the last hand-over in their order, and for each whether it was added. */
    private final LongArrayList changed = new LongArrayList();
    private long[] added = new long[4];
    private LongOpenHashSet second;
    private boolean anew = true;
    private final int expected;
    static long replayed;

    /** The table never gets smaller than {@code expected} needs, so with a good guess it is not made anew while one plays. */
    public Mirrored(int expected) {
        super(expected);
        this.expected = expected;
    }

    /** As many sections, or chunks, as can be around the player at the view distance that is set. */
    public static int around(int each) {
        try {
            int side = 2 * (Math.min(32, Minecraft.getInstance().options.renderDistance().get()) + 3) + 1;
            return side * side * each;
        } catch (RuntimeException e) {
            return 1024;
        }
    }

    /** The other set: the same table, no notes. */
    private static final class Second extends LongOpenHashSet {
        Second(Mirrored of) {
            super(of.expected);
            if (this.key.length == of.key.length) System.arraycopy(of.key, 0, this.key, 0, this.key.length);
            else this.key = of.key.clone();
            this.mask = of.mask;
            this.n = of.n;
            this.maxFill = of.maxFill;
            this.size = of.size;
            this.containsNull = of.containsNull;
        }
    }

    private void note(long k, boolean add) {
        if (this.anew) return;
        int i = this.changed.size();
        if (i > 1024 && i > this.size / 4) { // a copy is cheaper by then
            this.fresh();
            return;
        }
        if (i >> 6 == this.added.length) this.added = java.util.Arrays.copyOf(this.added, 2 * this.added.length);
        this.changed.add(k);
        if (add) this.added[i >> 6] |= 1L << i;
        else this.added[i >> 6] &= ~(1L << i);
    }

    private void fresh() {
        this.anew = true;
        this.changed.clear();
    }

    @Override
    public boolean add(long k) {
        boolean done = super.add(k);
        if (done) this.note(k, true);
        return done;
    }

    @Override
    public boolean remove(long k) {
        boolean done = super.remove(k);
        if (done) this.note(k, false);
        return done;
    }

    @Override
    public void clear() {
        super.clear();
        this.fresh();
        this.second = null; // it belongs to a world that is gone
    }

    /** The second set, equal to this one. Only when whoever got it last time is through with it. */
    public LongOpenHashSet second() {
        LongOpenHashSet s = this.second;
        if (!this.anew && s != null) {
            for (int i = 0, n = this.changed.size(); i < n; i++) {
                long k = this.changed.getLong(i);
                if ((this.added[i >> 6] & 1L << i) != 0) s.add(k);
                else s.remove(k);
            }
            replayed += this.changed.size();
            this.changed.clear();
            if (s.size() == this.size()) return s;
        }
        this.changed.clear();
        this.anew = false;
        return this.second = new Second(this);
    }

    /** A copy for anybody else is a plain set. */
    @Override
    public LongOpenHashSet clone() {
        return new LongOpenHashSet(this);
    }
}
