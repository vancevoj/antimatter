package ee.vance.antimatter.oled;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.SectionPos;

/**
 * A set of block positions stored as one 4096-bit page per section (the fill's open set). Neighbouring blocks share a
 * page, and the last page is kept at hand, so most lookups are a shift and a mask. Pages are reused across fills.
 */
public final class BlockBits {
    private final Long2ObjectOpenHashMap<long[]> pages = new Long2ObjectOpenHashMap<>();
    private final ObjectArrayList<long[]> spare = new ObjectArrayList<>();
    private final it.unimi.dsi.fastutil.longs.LongArrayList keys = new it.unimi.dsi.fastutil.longs.LongArrayList();
    private long lastKey = Long.MIN_VALUE;
    private long[] lastPage;
    private int size;

    public void clear() {
        for (long[] p : pages.values()) {
            java.util.Arrays.fill(p, 0L);
            spare.add(p);
        }
        pages.clear();
        keys.clear();
        lastKey = Long.MIN_VALUE;
        lastPage = null;
        size = 0;
    }

    public int size() {
        return size;
    }

    private long[] page(int x, int y, int z, boolean create) {
        long key = SectionPos.asLong(x >> 4, y >> 4, z >> 4);
        if (key == lastKey) {
            return lastPage;
        }
        long[] p = pages.get(key);
        if (p == null) {
            if (!create) {
                return null;
            }
            p = spare.isEmpty() ? new long[64] : spare.pop();
            pages.put(key, p);
            keys.add(key);
        }
        lastKey = key;
        lastPage = p;
        return p;
    }

    private static int bit(int x, int y, int z) {
        return ((y & 15) << 8) | ((z & 15) << 4) | (x & 15);
    }

    public boolean contains(int x, int y, int z) {
        long[] p = page(x, y, z, false);
        if (p == null) {
            return false;
        }
        int b = bit(x, y, z);
        return (p[b >>> 6] & (1L << b)) != 0;
    }

    /** Adds the block; false if it was there already. */
    public boolean add(int x, int y, int z) {
        long[] p = page(x, y, z, true);
        int b = bit(x, y, z);
        long m = 1L << b;
        if ((p[b >>> 6] & m) != 0) {
            return false;
        }
        p[b >>> 6] |= m;
        size++;
        return true;
    }

    /** The sections (packed {@link SectionPos}) that hold at least one block. */
    public it.unimi.dsi.fastutil.longs.LongArrayList sections() {
        return keys;
    }

    /** Any block in the section (packed {@link SectionPos}). */
    public boolean anyIn(long sectionKey) {
        return pages.containsKey(sectionKey);
    }
}
