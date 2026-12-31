package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.gpu.RenderPass;

import java.util.ArrayList;

/**
 * Where section meshes live: per chunk layer and vertex stream one shared page (one GL buffer) for every region.
 * Replaces the per-region buffers that grew by doubling (a GPU copy of the whole region each time) and were compacted
 * again a moment later: in flight with an RTX 4060 that was 708 grows (530 MB copied) and 335 compactions in 20 s. A
 * shared
 * page grows as the store fills, preparing large vertex buffers over several frames. After that, sections
 * leaving the view free ranges that new sections take, and nothing is copied or compacted.
 *
 * <p>One page per layer also keeps vanilla's section order: every section of an opaque layer is in the same buffer,
 * so its draw list is vanilla's visible-list order in one multi-draw (the per-region store regrouped sections by
 * region), and consecutive translucent sections always share a call on the base instance path. Own index ranges
 * (translucent sorted indices) live in
 * the page's own index arena. With {@link #FLIGHT_SLABS}, opaque sections instead get fixed vertex pages
 * paired with fixed face slots. Translucent sections keep their one shared buffer. Render thread only.
 */
final class Pages {
    /** First page of a pool, in bytes; each further page doubles up to {@link #MAX_PAGE}. */
    static final long FIRST_PAGE = 4096L << 10;
    /** 0 = one growing page per pool; above 0 = fixed pages of at most this size, never copied. */
    static final long MAX_PAGE = 0L << 10;
    /**
     * Order-free layers (solid, cutout) fed by a shader pack's vertex stream are kept in fixed pages up to this size
     * instead of one page that doubles: a doubling page with the pack's side stream cannot grow paced, so on an
     * integrated GPU every doubling was a render-thread stall of 100 to 600 ms (a whole new buffer allocated and the
     * old one copied). Depth decides what is visible in these layers, so drawing them from several pages is exact.
     */
    static final long PACK_PAGE = 65536L << 10;
    /** Eligible cold pools only. */
    static final boolean FLIGHT_SLABS = MAX_PAGE <= 0 && Feature.FIXED_SLOTS.on();
    static long slabsMade;
    static long slabsRetired;
    static long slabWrites;
    static long largestSlabBytes;
    /** An empty page is deleted once it has been empty this long (a burst of uploads does not create and delete it). */
    private static final long EMPTY_NANOS = 3_000_000_000L;

    /**
     * Base streams per layer ({@code MeshPrep.Info.baseStream}): 0 regular, 1 small, 2 float positions at 28 bytes, 3
     * float positions at 24 bytes (exact positions); plus {@link #FALLBACK} times the pack stream variant
     * ({@link #streamOf}) for each.
     */
    static final int STREAMS = 20;
    /**
     * Stream step per pack stream variant: 0 the layer's layout, 1 its full fallback ({@link ExtVertex#FULL_SCALED},
     * mean UV off the 2^-16 grid) while the store's pack stream is packed, then the pack dedup layouts reading from the
     * base stream: 2 UV2, 3 UV2 and colour, 4 colour. Each has its own pools, whose pages carry that record.
     */
    static final int FALLBACK = 4;

    /** The stream (and pools) of a section with base stream {@code base} and pack stream records in {@code side} (null: none). */
    static int streamOf(int base, ExtVertex.Layout side) {
        int v = side == null ? 0 : side == ExtVertex.FULL_SCALED ? 1
                : side.uv2Base ? side.colorBase ? 3 : 2 : side.colorBase ? 4 : 0;
        return base + FALLBACK * v;
    }

    private static Pool[][] pools = new Pool[0][STREAMS];
    /** The pack stream layout of every vertex page per layer (see {@link Arena#side}), null = none. */
    private static ExtVertex.Layout[] sideLayouts;
    /** A pack stream exists (pages beside it are laid out for it). */
    private static boolean sideOn;
    private static int nextId = 1;
    static long pagesMade;
    static long pagesDeleted;

    private Pages() {
    }

    static final class Pool {
        final int layer;
        final int stream;
        final int stride;
        final boolean slabs;
        /** Fixed pages for an order-free layer with a pack stream (see {@link #PACK_PAGE}). */
        final boolean fixedPages;
        final ArrayList<Page> pages = new ArrayList<>();
        long nextBytes = FIRST_PAGE;

        /** This pool's pack stream layout: the store's, or the full fallback for the fallback streams; null = none. */
        ExtVertex.Layout sideLayout() {
            ExtVertex.Layout[] all = sideLayouts;
            if (all == null) return null;
            ExtVertex.Layout l = layer < all.length && all[layer] != null ? all[layer] : ExtVertex.FULL;
            if (l.full()) return l;
            return switch (stream / FALLBACK) {
                case 1 -> ExtVertex.FULL_SCALED;
                case 2 -> l.dedup(true, false);
                case 3 -> l.dedup(true, true);
                case 4 -> l.dedup(false, true);
                default -> l;
            };
        }

        int sideUnit() {
            ExtVertex.Layout l = sideLayout();
            return l == null ? 0 : l.stride;
        }

        Pool(int layer, int stream, int stride) {
            this.layer = layer;
            this.stream = stream;
            this.stride = stride;
            // A pack stream feeds shadow draws too. Avoid fragmenting every pass.
            // Once created, keep this layout stable across live pack switches.
            this.slabs = FLIGHT_SLABS && (stream == 0 || stride == 16) && Terrain.orderFree[layer] && !sideOn
                    && PageSizes.units(layer, stream, stride, "v") < FlightSlab.units(stride, 0);
            this.fixedPages = !slabs && MAX_PAGE <= 0 && PACK_PAGE > 0 && (stream != 0 || sideOn) && Terrain.orderFree[layer];
        }

        long pageCap() {
            return MAX_PAGE > 0 ? MAX_PAGE : PACK_PAGE;
        }

        boolean onePage() {
            return MAX_PAGE <= 0 && !slabs && !fixedPages;
        }
    }

    /** One fixed-size vertex buffer and its vertex arrays (shared quad indices, own indices). */
    static final class Page {
        final Pool pool;
        /** Unique per page for the session (batch caches key on it). */
        final int id = nextId++;
        final Arena vertices;
        Arena indices;
        /** The recorded working sizes this page started from (PageSizes, units): compaction never goes below them. */
        long hintV;
        long hintI;
        int sections;
        long emptySince;
        // per-frame batch cache of the page-batched draw path (see Occlusion and Terrain buildList)
        long mark;
        final int[] count = new int[8];
        private int vaoSeq;
        private int vaoIdx;
        private int seqGen = -1;
        private int idxVGen = -1;
        private int seqFormat = -1;
        private int idxGen = -1;
        private int idxFormat = -1;
        private int seqInst = -1;
        private int idxInst = -1;

        private int seqSide = -1;
        private int idxSide = -1;
        private ExtVertex.Layout seqLayout;
        private ExtVertex.Layout idxLayout;
        /** Layout of this page's pack stream (null = none). */
        ExtVertex.Layout layout;

        Page(Pool pool, int units, boolean fixed) {
            this.pool = pool;
            this.vertices = new Arena(pool.stride, units, fixed);
            this.vertices.setSide(pool.sideUnit());
            this.layout = pool.sideLayout();
            narrow = CompactIndices.ENABLED && Terrain.orderFree[pool.layer] && !sideOn
                    && (pool.stride == 16 || pool.stride == Terrain.strideOf(Terrain.FORMAT_COMPACT) || pool.stride == Terrain.strideOf(Terrain.FORMAT_FIXED));
        }

        /** Quads the sequential index prefix at the start of the index arena covers (terrain.faceSkip), 0 = none. */
        int prefixQuads;
        private boolean narrow;
        private FlightSlab slots;

        int claimSkip(int vertexStart, int vertices, int n) {
            if (narrow && vertices > CompactIndices.MAX_QUADS * 4) {
                throw new IllegalArgumentException("Section exceeds compact face range");
            }
            if (slots == null) return n > 0 ? indices.alloc(n) : 0;
            int start = slots.claim(vertexStart, vertices, n);
            if (n > 0) slabWrites++;
            return start;
        }

        void freeSkip(int start, int count) {
            if (slots == null || start >= slots.reserved) {
                indices.free(start, count);
            } else {
                slots.release(count);
            }
        }

        /** One type per page keeps the existing batches, including depth ties between neighbouring sections. */
        RenderPass.IndexType indirectType(boolean indexed) {
            return CompactIndices.ENABLED && indexed && indices.unit == 2 ? RenderPass.IndexType.U16 : RenderPass.IndexType.U32;
        }

        /**
         * A noncanonical mesh or an explicit index upload needs the ordinary page. A short arena
         * holds only derived face lists, so it can be dropped without reading it back. Never switch
         * back while the page is live, even if the exceptional section is rebuilt or leaves.
         */
        void requireWide() {
            if (!narrow) return;
            narrow = false;
            if (indices == null) return;
            Occlusion.discardFaceLists(this);
            indices.delete();
            indices = null;
            slots = null;
            prefixQuads = 0;
            // Retain the prefix ahead of any custom range, exactly as on an ordinary wide page.
            ensureFacePrefix();
            CompactIndices.widened++;
        }

        /**
         * terrain.faceSkip: the index arena starts with vanilla's sequential quad pattern (0 1 2 2 3 0, ...),
         * so a section drawing its full mesh and one drawing its skip list share one element
         * buffer (one batch, vanilla's section order). False when the arena already holds other ranges.
         */
        boolean ensureFacePrefix() {
            int quads = narrow ? CompactIndices.MAX_QUADS : Occlusion.PREFIX_QUADS;
            if (prefixQuads >= quads) {
                return true;
            }
            if (indices != null) {
                return false;
            }
            int unit = narrow ? 2 : 4;
            if (pool.slabs) {
                // Reserve both the pattern and the face slots. Unusual custom index uploads
                // can still use the ordinary arena beyond the reservation.
                slots = new FlightSlab(vertices.capUnits, quads);
                indices = new Arena(unit, slots.reserved, false);
            } else {
                hintI = PageSizes.units(pool.layer, pool.stream, pool.stride, "i");
                indices = new Arena(unit, (int) Math.min(Integer.MAX_VALUE / unit, Math.max(quads * 6 + (1 << 16), hintI)), false);
            }
            int at = indices.alloc(slots == null ? quads * 6 : slots.reserved);
            if (at != 0) {
                return false;
            }
            if (narrow) {
                CompactIndices.initPrefix(indices);
            } else if (slots != null) {
                // Each new slab needs the same pattern. Reuse the shared quad buffer instead of
                // rebuilding and uploading a CPU array for each page during a flight.
                Terrain.QuadIndex.ensure(quads);
                TerrainGl.bufCopy(Terrain.QuadIndex.id(), 0, indices.id, 0, 24L * quads);
            } else {
                uploadPrefix(quads);
            }
            prefixQuads = quads;
            return true;
        }

        private void uploadPrefix(int quads) {
            long mem = org.lwjgl.system.MemoryUtil.nmemAlloc(24L * quads);
            try {
                for (int q = 0; q < quads; q++) {
                    long p = mem + 24L * q;
                    int v = 4 * q;
                    org.lwjgl.system.MemoryUtil.memPutInt(p, v);
                    org.lwjgl.system.MemoryUtil.memPutInt(p + 4, v + 1);
                    org.lwjgl.system.MemoryUtil.memPutInt(p + 8, v + 2);
                    org.lwjgl.system.MemoryUtil.memPutInt(p + 12, v + 2);
                    org.lwjgl.system.MemoryUtil.memPutInt(p + 16, v + 3);
                    org.lwjgl.system.MemoryUtil.memPutInt(p + 20, v);
                }
                indices.upload(0, mem, 24L * quads);
            } finally {
                org.lwjgl.system.MemoryUtil.nmemFree(mem);
            }
        }

        Arena indices(int need) {
            requireWide(); // explicit uploads and resorts always use the original int32 path
            if (indices == null) {
                hintI = PageSizes.units(pool.layer, pool.stream, pool.stride, "i");
                indices = new Arena(4, (int) Math.min(Integer.MAX_VALUE / 4, Math.max(Math.max(need * 2, 4096), hintI)), false);
            }
            return indices;
        }

        /**
         * Binds the vertex array for shared sequential indices or this page's own indices. {@code instBuf} is the
         * per-frame section offset buffer read as an instanced attribute (0 = none set up).
         */
        void bind(boolean indexed, int format, int quadIndexBuffer, int instBuf) {
            // the pack stream's attributes only while a pack draws: shaders off read exactly the base stream
            int side = Terrain.packStreamBound() ? vertices.side : 0;
            if (!indexed) {
                if (vaoSeq == 0) {
                    vaoSeq = TerrainGl.vaoCreate();
                }
                TerrainGl.vaoBind(vaoSeq);
                if (seqGen != vertices.generation || seqFormat != format || seqInst != instBuf || seqSide != side || seqLayout != layout) {
                    TerrainGl.vaoSetupTerrain(format, vertices.id, vertices.unit, pool.stream % FALLBACK == 3, quadIndexBuffer, side, layout);
                    TerrainGl.vaoSetupSectionOffset(instBuf);
                    seqGen = vertices.generation;
                    seqFormat = format;
                    seqInst = instBuf;
                    seqSide = side;
                    seqLayout = layout;
                }
            } else {
                if (indices == null) {
                    throw new IllegalStateException("indexed draw without index buffer");
                }
                if (vaoIdx == 0) {
                    vaoIdx = TerrainGl.vaoCreate();
                }
                TerrainGl.vaoBind(vaoIdx);
                if (idxVGen != vertices.generation || idxGen != indices.generation || idxFormat != format || idxInst != instBuf
                        || idxSide != side || idxLayout != layout) {
                    TerrainGl.vaoSetupTerrain(format, vertices.id, vertices.unit, pool.stream % FALLBACK == 3, indices.id, side, layout);
                    TerrainGl.vaoSetupSectionOffset(instBuf);
                    idxVGen = vertices.generation;
                    idxGen = indices.generation;
                    idxFormat = format;
                    idxInst = instBuf;
                    idxSide = side;
                    idxLayout = layout;
                }
            }
        }

        private long usedIndices() {
            if (indices == null) return 0;
            return indices.usedUnits - (slots == null ? 0 : slots.unused());
        }

        boolean empty() {
            // A page owns its sequential prefix permanently, even with zero sections.
            return vertices.usedUnits == 0 && usedIndices() == (slots == null ? 0 : slots.prefix);
        }

        long capacityBytes() {
            return (long) vertices.capUnits * (vertices.unit + vertices.sideUnit) + (indices != null ? (long) indices.capUnits * indices.unit : 0);
        }

        long usedBytes() {
            return vertices.usedUnits * (vertices.unit + vertices.sideUnit) + (indices != null ? usedIndices() * indices.unit : 0);
        }

        void delete() {
            vertices.delete();
            if (indices != null) {
                indices.delete();
                indices = null;
            }
            TerrainGl.vaoDelete(vaoSeq);
            TerrainGl.vaoDelete(vaoIdx);
            vaoSeq = 0;
            vaoIdx = 0;
        }
    }

    /**
     * Every vertex page gets a pack stream of {@code unit} bytes per vertex (contents undefined until its sections are
     * uploaded again), or loses it (0): no section moves, the base stream stays as it is.
     */
    static void setSide(ExtVertex.Layout[] layouts) {
        sideLayouts = layouts;
        sideOn = layouts != null;
        for (Pool[] byStream : pools) {
            for (Pool p : byStream) {
                if (p != null) {
                    for (Page pg : p.pages) {
                        pg.vertices.setSide(p.sideUnit());
                        pg.layout = p.sideLayout();
                    }
                }
            }
        }
    }

    static void resize(int layers) {
        deleteAll();
        pools = new Pool[layers][STREAMS];
    }

    private static Pool pool(int layer, int stream, int stride) {
        if (layer >= pools.length) {
            Pool[][] p = new Pool[layer + 1][];
            System.arraycopy(pools, 0, p, 0, pools.length);
            for (int i = pools.length; i < p.length; i++) {
                p[i] = new Pool[STREAMS];
            }
            pools = p;
        }
        Pool p = pools[layer][stream];
        if (p == null || p.stride != stride) {
            if (p != null) {
                for (Page pg : p.pages) {
                    pg.delete();
                }
            }
            p = new Pool(layer, stream, stride);
            pools[layer][stream] = p;
        }
        return p;
    }

    /** Result of {@link #alloc}: the start unit in the returned page. */
    static int allocStart;

    /**
     * Room for {@code n} vertices of one layer and stream: the page the section used before if it fits, else the first
     * page with room, else a new page. Sets {@link #allocStart}.
     */
    static Page alloc(int layer, int stream, int stride, int n, Page prefer) {
        Pool p = pool(layer, stream, stride);
        if (p.onePage()) {
            // one growing page per pool (vanilla's order in one buffer)
            if (p.pages.isEmpty()) {
                long hint = PageSizes.units(layer, stream, stride, "v");
                long bytes = Math.max(Math.max(FIRST_PAGE, (long) n * stride * 4), hint * stride);
                Page first = new Page(p, (int) Math.min(Integer.MAX_VALUE / stride, bytes / stride), false);
                first.hintV = hint;
                p.pages.add(first);
                pagesMade++;
            }
            Page pg = p.pages.get(0);
            return took(pg, pg.vertices.alloc(n));
        }
        if (prefer != null && prefer.pool == p) {
            int at = prefer.vertices.alloc(n);
            if (at >= 0) {
                return took(prefer, at);
            }
        }
        for (int i = 0; i < p.pages.size(); i++) {
            Page pg = p.pages.get(i);
            if (pg == prefer) {
                continue;
            }
            int at = pg.vertices.alloc(n);
            if (at >= 0) {
                return took(pg, at);
            }
        }
        int units;
        if (p.slabs) {
            units = FlightSlab.units(stride, n);
            slabsMade++;
            largestSlabBytes = Math.max(largestSlabBytes, (long) units * stride);
        } else {
            long bytes = Math.max(p.nextBytes, (long) n * stride);
            p.nextBytes = Math.min(p.pageCap(), p.nextBytes * 2);
            units = (int) Math.min(Integer.MAX_VALUE / stride, (bytes + stride - 1) / stride);
        }
        Page pg = new Page(p, units, true);
        p.pages.add(pg);
        pagesMade++;
        int at = pg.vertices.alloc(n);
        if (at < 0) {
            throw new IllegalStateException("new terrain page cannot hold " + n + " vertices");
        }
        return took(pg, at);
    }

    private static Page took(Page pg, int at) {
        allocStart = at;
        pg.sections++;
        pg.emptySince = 0;
        return pg;
    }

    /** A section layer's vertices (and own indices, if any) go back to their page. */
    static void free(Page pg, int vStart, int vCount, int iStart, int iCap) {
        if (pg == null) {
            return;
        }
        pg.vertices.free(vStart, vCount);
        if (iStart >= 0 && pg.indices != null) {
            pg.indices.free(iStart, iCap);
        }
        if (--pg.sections <= 0) {
            pg.sections = 0;
            pg.emptySince = System.nanoTime();
        }
    }

    /** Render thread, now and then: pages empty for a while are deleted (the GL keeps them until the GPU is done). */
    static void maintain() {
        long now = System.nanoTime();
        for (Pool[] byStream : pools) {
            for (Pool p : byStream) {
                if (p == null) {
                    continue;
                }
                if (p.slabs && !p.pages.isEmpty()) {
                    // Record the live footprint for a future single page, with one shared prefix.
                    long live = 0, indices = 0;
                    int prefix = 0;
                    for (Page pg : p.pages) {
                        live += pg.vertices.usedUnits;
                        int own = pg.slots == null ? 0 : pg.slots.prefix;
                        indices += pg.usedIndices() - own;
                        prefix = Math.max(prefix, own);
                    }
                    PageSizes.observe(p.layer, p.stream, p.stride, live, indices + prefix);
                } else if (p.onePage() && !p.pages.isEmpty()) {
                    Page first = p.pages.get(0);
                    PageSizes.observe(p.layer, p.stream, p.stride, first.vertices.usedUnits,
                            first.indices != null ? first.indices.usedUnits : 0);
                }
                for (int i = p.pages.size() - 1; i >= 0; i--) {
                    Page pg = p.pages.get(i);
                    if (pg.sections == 0 && pg.emptySince != 0 && now - pg.emptySince > EMPTY_NANOS && pg.empty()) {
                        pg.delete();
                        p.pages.remove(i);
                        pagesDeleted++;
                        if (p.slabs) slabsRetired++;
                        Terrain.storeChanged();
                    }
                }
                // the next new page starts from the size the remaining pages suggest
                long biggest = FIRST_PAGE;
                for (Page pg : p.pages) {
                    biggest = Math.max(biggest, (long) pg.vertices.capUnits * pg.vertices.unit);
                }
                p.nextBytes = p.onePage() ? FIRST_PAGE : Math.min(p.pageCap(), p.pages.isEmpty() ? FIRST_PAGE : biggest * 2);
            }
        }
        PageSizes.saveSoon();
    }

    // ---------------------------------------------------------------- giving memory back (terrain.shrink)

    /** An arena is compacted once nothing changed in it for this long. */
    private static final long SHRINK_QUIET_NS = 3000L * 1_000_000L;
    /** Only when it gives back at least this much. */
    private static final long SHRINK_MIN_BYTES = 8192L << 10;
    /** GPU copy issued per frame while compacting (spread so no frame carries a large copy). */
    private static final long SHRINK_BYTES_PER_FRAME = 2048L << 10;
    /** Starts only while the camera moves slower than this (blocks per second). */
    private static final double SHRINK_MAX_SPEED = 2.0;
    /** Compacts when capacity is above this many times the live data, down to 1.5 times it. */
    private static final double SHRINK_FACTOR = 2.0;
    /** New capacity as a multiple of the live data. */
    private static final double SHRINK_TARGET = 1.5;
    private static Arena moving;
    private static Arena growing;
    private static Page movingPage;
    private static long shrinkScan;
    private static long checkedUploads;

    private static boolean paced() {
        return ee.vance.antimatter.machine.Machine.gpuKind == ee.vance.antimatter.early.HardwareDefaults.GpuKind.DISCRETE;
    }

    /**
     * Render thread, every frame before anything draws. A large vertex page can prepare room for new
     * meshes under load. Once the player stops moving, unused space can shrink (terrain.shrink). An
     * arena whose capacity is over twice its live data, with nothing allocated, freed or written in it for a while and a
     * slow camera, is copied packed into a buffer of 1.5 times its live data, a slice per frame; any change in it drops
     * the copy. When all is copied, every section start is remapped and the new buffer replaces the old one. Exact: each
     * section draws the same bytes from its new place.
     */
    static void compactStep() {
        if (moving != null) {
            if (!moving.moving()) {
                moving = null; // dropped: something changed in it
                movingPage = null;
                return;
            }
            if (moving.stepMove(SHRINK_BYTES_PER_FRAME)) {
                Terrain.relocate(movingPage, moving);
                moving.finishMove();
                moving = null;
                movingPage = null;
            }
            return;
        }
        // An arena with a side stream stays on synchronous growth. A plain vertex page can keep its
        // draw offsets throughout the copy. Start at most one replacement, only during active growth.
        if (growing != null) {
            if (growing.stepGrowth(false)) {
                growing = null;
            }
            return;
        }
        if ((Terrain.frame() & 3) == 0 && Terrain.STATS.uploads != checkedUploads && paced()) {
            checkedUploads = Terrain.STATS.uploads;
            for (Pool[] byStream : pools) {
                for (Pool p : byStream) {
                    if (p != null && !p.pages.isEmpty() && p.pages.get(0).vertices.startGrowth()) {
                        growing = p.pages.get(0).vertices;
                        return;
                    }
                }
            }
        }
        if (!ee.vance.antimatter.core.Feature.TERRAIN_SHRINK.on() || (++shrinkScan & 15) != 0 || Terrain.speed() > SHRINK_MAX_SPEED) {
            return;
        }
        long now = System.nanoTime();
        for (Pool[] byStream : pools) {
            for (Pool p : byStream) {
                if (p == null) {
                    continue;
                }
                for (Page pg : p.pages) {
                    if (tryStart(pg, pg.vertices, now) || pg.indices != null && tryStart(pg, pg.indices, now)) {
                        return;
                    }
                }
            }
        }
    }

    private static boolean tryStart(Page pg, Arena a, long now) {
        if (a.fixed || a.moving() || now - a.lastTouch < SHRINK_QUIET_NS || a.capUnits < SHRINK_FACTOR * a.usedUnits) {
            return false;
        }
        long live = a.liveUnits();
        long floor = a == pg.vertices ? Math.max(FIRST_PAGE / a.unit, pg.hintV) : Math.max(4096, pg.hintI);
        long target = Math.max(floor, ((long) (live * SHRINK_TARGET) + 4095) & ~4095L);
        if (target >= a.capUnits || target < live || (a.capUnits - target) * a.unit < SHRINK_MIN_BYTES) {
            return false;
        }
        a.startMove((int) target);
        moving = a;
        movingPage = pg;
        return true;
    }

    static void deleteAll() {
        growing = null;
        CompactIndices.delete();
        for (Pool[] byStream : pools) {
            for (int s = 0; s < byStream.length; s++) {
                Pool p = byStream[s];
                if (p == null) {
                    continue;
                }
                for (Page pg : p.pages) {
                    pg.delete();
                }
                byStream[s] = null;
            }
        }
    }

    static long usedBytes() {
        long b = 0;
        for (Pool[] byStream : pools) {
            for (Pool p : byStream) {
                if (p != null) {
                    for (Page pg : p.pages) {
                        b += pg.usedBytes();
                    }
                }
            }
        }
        return b;
    }

    static int pageCount() {
        int n = 0;
        for (Pool[] byStream : pools) {
            for (Pool p : byStream) {
                if (p != null) {
                    n += p.pages.size();
                }
            }
        }
        return n;
    }
}
