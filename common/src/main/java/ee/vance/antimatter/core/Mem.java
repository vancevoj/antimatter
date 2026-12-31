package ee.vance.antimatter.core;

import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.nio.Buffer;
import java.nio.ByteBuffer;

/** Straight access to direct memory, for the few loops that write many thousand vertices per frame. */
public final class Mem {
    public static final Unsafe U;
    private static final long ADDRESS, INTS;

    static {
        try {
            Field f = Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            U = (Unsafe) f.get(null);
            ADDRESS = U.objectFieldOffset(Buffer.class.getDeclaredField("address"));
            INTS = U.arrayBaseOffset(int[].class);
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private Mem() {
    }

    /** Where a direct buffer starts (its position does not count). */
    public static long address(ByteBuffer b) { return U.getLong(b, ADDRESS); }

    public static void copy(int[] from, int first, long to, int count) { U.copyMemory(from, INTS + first * 4L, null, to, count * 4L); }

    public static void copy(long from, long to, long bytes) { U.copyMemory(null, from, null, to, bytes); }

    public static void copy(long from, int[] to, int first, int count) { U.copyMemory(null, from, to, INTS + first * 4L, count * 4L); }
}
