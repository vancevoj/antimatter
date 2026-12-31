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

    public static byte[] pack(long[] columns) {
        byte[] raw = new byte[BYTES];
        int at = 0;
        for (int shift = 0; shift < 64; shift += 8) {
            byte before = 0;
            for (int i = 0; i < LandKey.COLUMNS; i++) {
                byte b = (byte) (columns[i] >>> shift);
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
