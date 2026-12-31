package ee.vance.antimatter.light;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.Arrays;

/** A DataLayer row stores x=0 in the lowest nibble and x=15 in the highest, on every host. */
final class LightRows {
    private static final VarHandle ROW = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);
    private static final long ONES = 0x1111_1111_1111_1111L;
    private static final int ALL = (1 << 27) - 1;
    /** Nine bits per X slice. The centre is bit 4, Y neighbours are 3 bits away, Z neighbours 1 bit. */
    private static final int[] YZ = new int[256];

    static {
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                int bits = 1 << 4;
                if (z == 0) bits |= bits >> 1;
                if (z == 15) bits |= bits << 1;
                if (y == 0) bits |= bits >> 3;
                if (y == 15) bits |= bits << 3;
                YZ[y * 16 + z] = bits;
            }
        }
    }

    private LightRows() {
    }

    /** Bit (dx+1)*9 + (dy+1)*3 + dz+1 marks a mesh whose one-block shell contains a changed nibble. */
    static int mask(byte[] a, int fillA, byte[] b, int fillB) {
        if (a == null && b == null) {
            return fillA == fillB ? 0 : ALL;
        }
        if (a != null && b != null && Arrays.equals(a, b)) {
            return 0;
        }
        // A fill outside the nibble range differs from every explicit value.
        if ((a == null && (fillA & ~15) != 0) || (b == null && (fillB & ~15) != 0)) {
            return ALL;
        }
        long packedA = ONES * fillA;
        long packedB = ONES * fillB;
        int mask = 0;
        for (int row = 0; row < 256; row++) {
            long from = a == null ? packedA : (long) ROW.get(a, row * 8);
            long to = b == null ? packedB : (long) ROW.get(b, row * 8);
            long delta = from ^ to;
            if (delta == 0) continue;
            int yz = YZ[row];
            mask |= yz << 9;
            if ((delta & 15) != 0) mask |= yz;
            if ((delta >>> 60) != 0) mask |= yz << 18;
            if (mask == ALL) break;
        }
        return mask;
    }
}
