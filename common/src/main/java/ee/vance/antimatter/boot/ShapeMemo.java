package ee.vance.antimatter.boot;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** Identity memo for shape merges inside block state cache building ({@code boot.shapeMemo}). */
public final class ShapeMemo {
    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);
    private static final int LIMIT = 1 << 16;
    private static volatile Table memo = new Table(LIMIT);
    private static final AtomicLong hits = new AtomicLong(), misses = new AtomicLong();

    /**
     * Retain the most recent answer in each slot. Different inputs may evict one another. Three identity checks
     * guard every hit, and one immutable entry holds the key and value together even if a worker replaces it.
     */
    static final class Table {
        private record Entry(VoxelShape a, VoxelShape b, BooleanOp op, boolean answer) {}
        private final AtomicReferenceArray<Entry> entries;

        Table(int capacity) {
            if (capacity < 1 || Integer.bitCount(capacity) != 1) {
                throw new IllegalArgumentException("Expected a power of two");
            }
            entries = new AtomicReferenceArray<>(capacity);
        }

        private int slot(VoxelShape a, VoxelShape b, BooleanOp op) {
            int h = (System.identityHashCode(a) * 31 + System.identityHashCode(b)) * 31 + System.identityHashCode(op);
            return (h ^ (h >>> 16)) & (entries.length() - 1);
        }

        Boolean get(VoxelShape a, VoxelShape b, BooleanOp op) {
            Entry e = entries.get(slot(a, b, op));
            return e != null && e.a == a && e.b == b && e.op == op ? e.answer : null;
        }

        void put(VoxelShape a, VoxelShape b, BooleanOp op, boolean answer) {
            entries.set(slot(a, b, op), new Entry(a, b, op, answer));
        }
    }

    private ShapeMemo() {
    }

    public static void enter() {
        DEPTH.get()[0]++;
    }

    public static void exit() {
        int[] d = DEPTH.get();
        if (d[0] > 0) {
            d[0]--;
        }
    }

    public static boolean join(VoxelShape a, VoxelShape b, BooleanOp op, Operation<Boolean> original) {
        Table table = memo;
        if (table == null || DEPTH.get()[0] == 0 || !Feature.BOOT_SHAPE_MEMO.on()) {
            return original.call(a, b, op);
        }
        Boolean answer;
        try {
            answer = table.get(a, b, op);
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_SHAPE_MEMO, t);
            return original.call(a, b, op);
        }
        if (answer != null) {
            hits.incrementAndGet();
            return answer;
        }
        boolean full = original.call(a, b, op);
        misses.incrementAndGet();
        try {
            table.put(a, b, op, full);
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_SHAPE_MEMO, t);
        }
        return full;
    }

    /** Drop the table itself and avoid future lookups on both client and server. */
    public static void clear() {
        ee.vance.antimatter.boot.stage.ShapeOnce.closeFaces();
        if (memo != null) {
            memo = null;
        }
    }

    public static String report() {
        return String.format("Shape memo: %d merges answered from the memo, %d computed, %d slots", hits.get(), misses.get(), LIMIT);
    }
}
