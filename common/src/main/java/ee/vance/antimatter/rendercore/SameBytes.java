package ee.vance.antimatter.rendercore;

import ee.vance.antimatter.core.Feature;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * The last vertex bytes one vertex buffer stored ({@code render.sameBytes}). An upload of the very same bytes (compared
 * byte for byte, at most {@link #MAX} of them) leaves the buffer's store as it is: the draw that follows reads the same
 * data either way. Every store change of a vertex buffer goes through vanilla's upload, which asks here first, so the
 * remembered bytes always describe the store. Render thread only.
 */
public final class SameBytes {
    public static final int MAX = 256;
    public static long kept;
    public static long sent;
    private final byte[] last = new byte[MAX];
    private int length = -1;

    /** True: send the upload (and remember its bytes); false: the store already holds exactly these bytes. */
    public boolean upload(boolean dynamic, ByteBuffer data) {
        int n = data.remaining();
        if (!dynamic || n > MAX || !Feature.SAME_BYTES.on()) {
            length = -1;
            return true;
        }
        long a = MemoryUtil.memAddress(data);
        boolean same = n == length;
        for (int i = 0; same && i < n; i++) {
            same = last[i] == MemoryUtil.memGetByte(a + i);
        }
        if (same) {
            kept++;
            return false;
        }
        for (int i = 0; i < n; i++) {
            last[i] = MemoryUtil.memGetByte(a + i);
        }
        length = n;
        sent++;
        return true;
    }
}
