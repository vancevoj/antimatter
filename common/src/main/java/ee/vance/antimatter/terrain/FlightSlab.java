package ee.vance.antimatter.terrain;

/**
 * Fixed storage for the stock opaque layers. Every group of four vertices has room
 * for six face indices immediately after the page's shared sequential pattern.
 * A different face mask only overwrites this group's own slots. Vertex allocation
 * and release control their lifetime, so no second heap can fragment or grow.
 */
final class FlightSlab {
    private static final int BYTES = 8 << 20;

    private final int capacity;
    final int prefix;
    final int reserved;
    private int live;

    FlightSlab(int vertices, int prefixQuads) {
        if (vertices < 0 || prefixQuads < 0) throw new IllegalArgumentException("Negative terrain capacity");
        capacity = vertices;
        prefix = Math.multiplyExact(prefixQuads, 6);
        reserved = Math.addExact(prefix, Math.multiplyExact(vertices / 4, 6));
        if (reserved > Integer.MAX_VALUE / 4) {
            throw new IllegalArgumentException("Terrain index slab too large");
        }
    }

    /** Keep the common case bounded. A single oversized mesh needs its own larger page. */
    static int units(int stride, int need) {
        if (stride <= 0 || need < 0 || need > Integer.MAX_VALUE / stride) {
            throw new IllegalArgumentException("Terrain mesh too large");
        }
        return Math.max(need, (BYTES / stride) & ~3);
    }

    /** Index offset for the section. Even an empty skip list has no effect on the allocator. */
    int claim(int vertexStart, int vertices, int count) {
        if (vertexStart < 0 || vertices < 0 || count < 0 || count % 6 != 0 || count / 6 > vertices / 4
                || (long) vertexStart + vertices > capacity) {
            throw new IllegalArgumentException("Face list outside terrain slab");
        }
        if (count == 0) return 0;
        int start = prefix + (vertexStart / 4) * 6;
        if (count > unused()) throw new IllegalStateException("Face slots already full");
        live += count;
        return start;
    }

    void release(int count) {
        if (count < 0 || count > live) throw new IllegalStateException("Invalid face slot release");
        live -= count;
    }

    int unused() {
        return reserved - prefix - live;
    }
}
