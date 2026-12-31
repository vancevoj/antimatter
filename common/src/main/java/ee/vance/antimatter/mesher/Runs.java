package ee.vance.antimatter.mesher;

import ee.vance.antimatter.modern.FaceOrder;
import ee.vance.antimatter.modern.Undersides;
import org.lwjgl.system.MemoryUtil;

import java.lang.ref.Cleaner;
import java.util.Arrays;

/** The faces of one layer while a section is built: one run of finished 32 byte faces per side they look to, and the different quads among them. */
final class Runs {
    static final int FACE = 32;
    private static final int MADE = FaceOrder.SIDES;
    /** Frees the memory of a builder whose thread has ended. */
    private static final Cleaner CLEANER = Cleaner.create();

    /** What has to be freed: the runs, and behind them the quads of fluids. Must not know the Runs it belongs to. */
    private static final class Memory implements Runnable {
        final long[] at = new long[FaceOrder.SIDES + 1];

        @Override
        public void run() {
            for (long p : at) if (p != 0) MemoryUtil.nmemFree(p);
        }
    }

    private final Memory memory = new Memory();
    private final long[] from = memory.at, at = new long[FaceOrder.SIDES], end = new long[FaceOrder.SIDES];
    /** The records of the quads in the order they were first used, and in which blocks each stands: 16 bits per axis. */
    long[] kind = new long[256], seen = new long[256];
    int kinds;
    /** Faces of blocks that stand a little beside their place are measured one by one. */
    private final float[] box = new float[FaceOrder.SIDES * 6], near = new float[FaceOrder.SIDES];

    // ---- quads of fluids: made anew for each face, found again by content
    private int madeRoom, madeCount;
    private int[] table = new int[1024];

    Runs() {
        CLEANER.register(this, memory);
        clearBoxes();
    }

    private void clearBoxes() {
        for (int i = 0; i < box.length; i++) box[i] = i % 6 < 3 ? Float.MAX_VALUE : -Float.MAX_VALUE;
        Arrays.fill(near, Float.MAX_VALUE);
    }

    void clear() {
        System.arraycopy(from, 0, at, 0, at.length); // from has one more
        kinds = 0;
        if (madeCount != 0) {
            Arrays.fill(table, 0);
            madeCount = 0;
        }
        clearBoxes();
    }

    int use(long record) {
        if (kinds == kind.length) {
            kind = Arrays.copyOf(kind, kinds * 2);
            seen = Arrays.copyOf(seen, kinds * 2);
        }
        kind[kinds] = record;
        seen[kinds] = 0;
        return kinds++;
    }

    /** @param d for shader packs, where the game leaves eight bytes free */
    void face(int side, long a, long b, long c, long d) {
        long p = at[side];
        if (p == end[side]) p = grow(side);
        MemoryUtil.memPutLong(p, a);
        MemoryUtil.memPutLong(p + 8, b);
        MemoryUtil.memPutLong(p + 16, c);
        MemoryUtil.memPutLong(p + 24, d);
        at[side] = p + FACE;
    }

    private long grow(int side) {
        long used = at[side] - from[side], room = Math.max(128 * FACE, (end[side] - from[side]) * 2);
        from[side] = MemoryUtil.nmemReallocChecked(from[side], room);
        end[side] = from[side] + room;
        return at[side] = from[side] + used;
    }

    /** A face whose block does not stand exactly at its place: into the box of its side. */
    void measure(long record, int side, int place) {
        float n = MemoryUtil.memGetFloat(record + Records.NEAR) + FaceOrder.along(side, place);
        if (n < near[side]) near[side] = n;
        FaceOrder.grow(box, side * 6, record + Records.BOX, place);
    }

    /** A place to write a fluid's quad to, valid until {@link #same}. */
    long draft() {
        if (madeCount == madeRoom) {
            int room = Math.max(256, madeRoom * 2);
            long old = memory.at[MADE], made = memory.at[MADE] = MemoryUtil.nmemReallocChecked(old, (long) room * Records.SIZE);
            madeRoom = room;
            for (int i = 0; i < kinds; i++) if (kind[i] >= old && kind[i] < old + (long) madeCount * Records.SIZE) kind[i] += made - old;
        }
        return memory.at[MADE] + (long) madeCount * Records.SIZE;
    }

    /** The number of the drafted quad: that of an equal one before it, or a new one. */
    int same(long draft, int direction) {
        MemoryUtil.memPutInt(draft + Records.DIRECTION, direction);
        int mask = table.length - 1, i = Records.hash(draft) & mask;
        for (int e; (e = table[i]) != 0; i = i + 1 & mask) if (Records.same(kind[e - 1], draft)) return e - 1;
        Records.finish(draft, direction);
        madeCount++;
        int k = use(draft);
        table[i] = k + 1;
        if (madeCount > table.length / 2) {
            int[] old = table;
            table = new int[old.length * 2];
            for (int e : old) {
                if (e == 0) continue;
                int j = Records.hash(kind[e - 1]) & table.length - 1;
                while (table[j] != 0) j = j + 1 & table.length - 1;
                table[j] = e;
            }
        }
        return k;
    }

    int faces() {
        long n = 0;
        for (int s = 0; s < FaceOrder.SIDES; s++) n += at[s] - from[s];
        return (int) (n / FACE);
    }

    /** Writes the faces, side by side, and behind them the quads. */
    void write(long to) {
        for (int s = 0; s < FaceOrder.SIDES; s++) {
            long n = at[s] - from[s];
            if (n == 0) continue;
            MemoryUtil.memCopy(from[s], to, n);
            to += n;
        }
        for (int i = 0; i < kinds; i++, to += Records.QUAD) MemoryUtil.memCopy(kind[i], to, Records.QUAD);
    }

    /** All of it as one number. */
    long sum(long h) {
        long x = h, y = h * 0x9E3779B97F4A7C15L;
        for (int s = 0; s < FaceOrder.SIDES; s++) {
            x += s;
            for (long p = from[s], e = at[s]; p < e; p += FACE) {
                x = Long.rotateLeft(x ^ MemoryUtil.memGetLong(p), 27) * 0xBF58476D1CE4E5B9L + MemoryUtil.memGetLong(p + 8);
                y = Long.rotateLeft(y ^ MemoryUtil.memGetLong(p + 16) ^ MemoryUtil.memGetLong(p + 24) * 0xD6E8FEB86659FD93L, 31) * 0x94D049BB133111EBL + x;
            }
        }
        for (int i = 0; i < kinds; i++) {
            for (long p = kind[i], e = p + Records.QUAD; p < e; p += Records.CORNER) {
                x = Long.rotateLeft(x ^ MemoryUtil.memGetLong(p), 27) * 0xBF58476D1CE4E5B9L + MemoryUtil.memGetLong(p + 8);
                y = Long.rotateLeft(y ^ MemoryUtil.memGetLong(p + 16), 31) * 0x94D049BB133111EBL + x;
            }
        }
        x ^= y;
        x = (x ^ x >>> 33) * 0xFF51AFD7ED558CCDL;
        return x ^ x >>> 33;
    }

    /** Every quad was seen in whole blocks only: its outermost places give the same box as all of them. */
    private void measureKinds(boolean sides) {
        for (int i = 0; i < kinds; i++) {
            long m = seen[i];
            if (m == 0) continue;
            int x = (int) m & 0xFFFF, y = (int) (m >>> 16) & 0xFFFF, z = (int) (m >>> 32) & 0xFFFF;
            int low = place(Integer.numberOfTrailingZeros(x), Integer.numberOfTrailingZeros(y), Integer.numberOfTrailingZeros(z));
            int high = place(31 - Integer.numberOfLeadingZeros(x), 31 - Integer.numberOfLeadingZeros(y), 31 - Integer.numberOfLeadingZeros(z));
            int side = sides ? Records.side(kind[i]) : 0;
            measure(kind[i], side, low);
            measure(kind[i], side, high);
        }
    }

    static int place(int x, int y, int z) {
        return x * 15 + 7 | y * 15 + 7 << 8 | z * 15 + 7 << 16;
    }

    /** @param holes the layer of faces with holes: whether one of them moves is noted as well */
    FaceOrder order(boolean holes) {
        measureKinds(true);
        int[] ends = new int[FaceOrder.SIDES];
        int sum = 0;
        for (int s = 0; s < FaceOrder.SIDES; s++) ends[s] = sum += (int) ((at[s] - from[s]) / FACE);
        FaceOrder o = FaceOrder.made(ends, near, box);
        for (int i = 0; holes && !o.moving && i < kinds; i++) o.moving = FaceOrder.movingKind(kind[i]);
        return o;
    }

    /** For a layer that keeps the order of its blocks: only the box around everything. */
    FaceOrder around() {
        measureKinds(false);
        return FaceOrder.made(null, null, box);
    }

    /** The undersides among the faces of a layer in one run (see {@link Undersides}). */
    Undersides undersides() {
        boolean any = false;
        for (int i = 0; i < kinds && !any; i++) any = Records.side(kind[i]) == 0;
        if (!any) return null;
        int faces = faces(), n = 0;
        boolean[] down = new boolean[faces];
        float top = -Float.MAX_VALUE;
        for (int i = 0; i < faces; i++) {
            long f = from[FaceOrder.FREE] + (long) i * FACE, r = kind[MemoryUtil.memGetInt(f + 20)];
            if (Records.side(r) != 0) continue;
            down[i] = true;
            n++;
            top = Math.max(top, MemoryUtil.memGetFloat(r + Records.BOX + 16) + ((MemoryUtil.memGetInt(f) >> 8 & 255) - 7) / 15.0F);
        }
        return Undersides.made(down, n, top);
    }
}
