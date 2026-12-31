package ee.vance.antimatter.terrain;

/**
 * 8x4x8 render sections (128 x 64 x 128 blocks) that share one block of camera offsets. A section's place in the
 * region (its slot, 0 to 255) is written into each of its vertices; the vertex shader looks up that section's camera
 * offset by slot, so the region's sections in one page draw with one multi-draw. Meshes themselves live in shared
 * pages (Pages); on GL 4.3 the page-batched path reads offsets by base instance and needs no region at all.
 */
final class Region {
    static final int SX = 8;
    static final int SY = 4;
    static final int SZ = 8;

    final long key;
    final Layer[] layers = new Layer[Terrain.LAYERS];
    /** The section in each slot. */
    final SectionData[] members = new SectionData[256];
    int sections;
    // per frame (offset table)
    long frameMark;
    int minSlot;
    // GL 3.3 query occlusion: this frame's candidate group per octant (4x2x4 sections)
    final long[] qMark = new long[8];
    final int[] qGroup = new int[8];
    int maxSlot;
    int base;
    /** Region coordinates (in regions), from the key. */
    final int rx;
    final int ry;
    final int rz;
    // another camera's pass (ShadowDraw): its own offset table base, generation and occupied slots
    int shadowBase;
    long shadowMark;
    long[] shadowSlots;
    int shadowMin;
    int shadowMax;

    Region(long key) {
        this.key = key;
        this.rx = (int) (key >> 42);
        this.rz = (int) (key << 22 >> 42);
        this.ry = (int) (key << 44 >> 44);
    }

    /** Origin of the section in a slot, in blocks. */
    int originX(int slot) {
        return (rx * SX + (slot & 7)) << 4;
    }

    int originY(int slot) {
        return (ry * SY + (slot >> 6 & 3)) << 4;
    }

    int originZ(int slot) {
        return (rz * SZ + (slot >> 3 & 7)) << 4;
    }

    static long key(int sx, int sy, int sz) {
        long rx = Math.floorDiv(sx, SX);
        long ry = Math.floorDiv(sy, SY);
        long rz = Math.floorDiv(sz, SZ);
        return (rx & 0x3FFFFFL) << 42 | (rz & 0x3FFFFFL) << 20 | (ry & 0xFFFFFL);
    }

    static int slot(int sx, int sy, int sz) {
        return Math.floorMod(sx, SX) | Math.floorMod(sz, SZ) << 3 | Math.floorMod(sy, SY) << 6;
    }

    Layer layer(int l) {
        Layer rl = layers[l];
        if (rl == null) {
            rl = new Layer();
            layers[l] = rl;
        }
        return rl;
    }

    void deleteLayer(int l) {
        Terrain.storeChanged();
        layers[l] = null;
    }

    void delete() {
        for (int l = 0; l < layers.length; l++) {
            deleteLayer(l);
        }
    }

    /**
     * One chunk layer of a region: bookkeeping only (its sections' meshes live in shared pages, see Pages).
     */
    static final class Layer {
        int sections;
        // per-frame draw batching (see Terrain.drawLayer)
        long mark;
        /**
         * Batch index per key in the current pass (-1 = none yet). Key = kind (bit 0 indexed, bit 1 occlusion
         * candidate, bit 2 packed stream); occlusion candidates of the GL 3.3 path use 8 + octant * 8 + kind. A batch
         * is also per page: the cached batch is used only when its page matches.
         */
        final int[] count = new int[72];
    }
}
