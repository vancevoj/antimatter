package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Feature;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteOrder;

/**
 * Section-relative indices for opaque face lists. A draw's base vertex still addresses the
 * entire page. Leave 0xffff unused even on a context with fixed primitive restart enabled.
 */
final class CompactIndices {
    static final boolean ENABLED = Feature.COMPACT_INDICES.on();
    static final int MAX_QUADS = 0xffff / 4;
    static final int PREFIX_BYTES = MAX_QUADS * 12;
    private static final boolean LITTLE = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static int prefix;
    static long pages;
    static long widened;
    static long savedBytes;

    private CompactIndices() {}

    static boolean fits(int vertices, int indices) {
        return vertices >= 0 && vertices <= MAX_QUADS * 4 && (vertices & 3) == 0 && indices == vertices / 4 * 6;
    }

    /** Writes at most 12 bytes per source quad. Returns the number of indices in the filtered list. */
    static int write(long dst, int quads, byte[] bins, int mask) {
        if (quads < 0 || quads > MAX_QUADS || bins != null && bins.length < quads) {
            throw new IllegalArgumentException("Invalid compact face list");
        }
        long p = dst;
        for (int q = 0; q < quads; q++) {
            if (bins != null && (mask & (1 << bins[q])) == 0) continue;
            // Three aligned stores for 0 1 2 2 3 0. v has two low zero bits in both halves.
            int v = (q * 4) * 0x10001;
            MemoryUtil.memPutInt(p, v | (LITTLE ? 0x00010000 : 0x00000001));
            MemoryUtil.memPutInt(p + 4, v | 0x00020002);
            MemoryUtil.memPutInt(p + 8, v | (LITTLE ? 0x00000003 : 0x00030000));
            p += 12;
        }
        return (int) ((p - dst) / 2);
    }

    /** Upload the shared pattern once, including when a flight creates several slabs. */
    static void initPrefix(Arena indices) {
        if (indices.unit != 2 || indices.capUnits < MAX_QUADS * 6) {
            throw new IllegalArgumentException("Invalid compact index arena");
        }
        if (prefix == 0) {
            var data = MemoryUtil.memAlloc(PREFIX_BYTES);
            try {
                write(MemoryUtil.memAddress(data), MAX_QUADS, null, 0);
                prefix = TerrainGl.bufCreate();
                TerrainGl.bufData(prefix, data, TerrainGl.STATIC);
            } finally {
                MemoryUtil.memFree(data);
            }
        }
        TerrainGl.bufCopy(prefix, 0, indices.id, 0, PREFIX_BYTES);
        pages++;
    }

    static void delete() {
        if (prefix != 0) {
            TerrainGl.bufDelete(prefix);
            prefix = 0;
        }
    }
}
