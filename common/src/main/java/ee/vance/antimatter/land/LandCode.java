package ee.vance.antimatter.land;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** A piece's columns as few bytes: byte by byte the difference to the column before, then compressed. */
public final class LandCode {
    private static final int BYTES = LandKey.COLUMNS * 8;

    private LandCode() {
    }

    /** Of an array with several floors only the first. */
    public static byte[] pack(long[] columns) {
        return pack(columns, 0);
    }

    /** All floors but the first ({@link LandStack}), or null: there is only that one. Each is a number of bytes and those bytes. */
    static byte[] floors(long[] columns) {
        int n = LandKey.COLUMNS, floors = columns.length / n;
        if (floors < 2) return null;
        byte[][] packed = new byte[floors - 1][];
        int length = 0;
        for (int k = 1; k < floors; k++) length += 4 + (packed[k - 1] = pack(columns, k * n)).length;
        java.nio.ByteBuffer out = java.nio.ByteBuffer.allocate(length);
        for (byte[] p : packed) out.putInt(p.length).put(p);
        return out.array();
    }

    /** The first floor with all others. Damaged ones are left out. */
    static long[] floors(long[] first, byte[] packed) {
        int n = LandKey.COLUMNS;
        long[] all = first;
        java.nio.ByteBuffer in = java.nio.ByteBuffer.wrap(packed);
        try {
            for (int k = 1; k < LandStack.MOST && in.remaining() > 4; k++) {
                int length = in.getInt();
                if (length < 0 || length > in.remaining()) break;
                byte[] p = new byte[length];
                in.get(p);
                long[] c = unpack(p);
                all = java.util.Arrays.copyOf(all, (k + 1) * n);
                System.arraycopy(c, 0, all, k * n, n);
            }
        } catch (IOException e) {
            // what is there so far
        }
        return all;
    }

    private static byte[] pack(long[] columns, int first) {
        byte[] raw = new byte[BYTES];
        int at = 0;
        for (int shift = 0; shift < 64; shift += 8) {
            byte before = 0;
            for (int i = 0; i < LandKey.COLUMNS; i++) {
                byte b = (byte) (columns[first + i] >>> shift);
                raw[at++] = (byte) (b - before);
                before = b;
            }
        }
        Deflater d = new Deflater(3, true);
        try {
            d.setInput(raw);
            d.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(2048);
            byte[] part = new byte[4096];
            while (!d.finished()) out.write(part, 0, d.deflate(part));
            return out.toByteArray();
        } finally {
            d.end();
        }
    }

    public static long[] unpack(byte[] packed) throws IOException {
        byte[] raw = new byte[BYTES];
        Inflater inf = new Inflater(true);
        try {
            inf.setInput(packed);
            int n = 0;
            while (n < BYTES) {
                int got = inf.inflate(raw, n, BYTES - n);
                if (got == 0) throw new IOException("a piece of distant land is cut short");
                n += got;
            }
        } catch (DataFormatException e) {
            throw new IOException("a piece of distant land is damaged", e);
        } finally {
            inf.end();
        }
        long[] columns = new long[LandKey.COLUMNS];
        int at = 0;
        for (int shift = 0; shift < 64; shift += 8) {
            byte before = 0;
            for (int i = 0; i < LandKey.COLUMNS; i++) {
                before += raw[at++];
                columns[i] |= (before & 255L) << shift;
            }
        }
        return columns;
    }
}
