package ee.vance.antimatter.light;

import ee.vance.antimatter.mixin.lightengine.EngineAccess;
import ee.vance.antimatter.mixin.lightengine.LayerDataAccess;
import ee.vance.antimatter.mixin.lightengine.StorageAccess;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.LightChunk;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.lighting.DataLayerStorageMap;
import net.minecraft.world.level.lighting.LightEngine.QueueEntry;

/**
 * One light engine's working set for a run (light.engine). The published data stays vanilla's: the same
 * {@code DataLayer} objects in the same section maps, the same changed-section and remesh sets, the same queues. What
 * is new is a direct-mapped table of the sections a run touches, filled once per section per run: its light layer
 * (vanilla's {@code getLayer}), whether this run already owns a private copy of it (vanilla's copy on first write), its
 * block section (read straight from the palette where vanilla's chunk would do exactly that), whether light is on in
 * its column, and which remesh marks it already made. The inner loop then works on these without map lookups or set
 * inserts. The table holds nothing between runs: everything is looked up again at the start of the next one.
 */
public abstract class LightRun {
    /** 16 x 16 x 16 sections, direct mapped by the low 4 bits of each section coordinate. */
    private static final int SLOTS = 4096;
    private static final long EMPTY = Long.MAX_VALUE;
    static final byte NO_CHUNK = 0;
    static final byte DIRECT = 1;
    static final byte GENERIC = 2;
    static final Direction[] DIRS = Direction.values();
    static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState BEDROCK = Blocks.BEDROCK.defaultBlockState();

    final EngineAccess engine;
    final StorageAccess storage;
    final DataLayerStorageMap<?> map;
    final LongSet changed;
    final LongSet affected;
    final LongSet lightColumns;
    final LightChunkGetter chunks;
    final LongArrayFIFOQueue decreases;
    final LongArrayFIFOQueue increases;
    /** For the position-dependent block calls (opacity, emission); same values vanilla passes. */
    final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos statePos = new BlockPos.MutableBlockPos();
    BlockGetter level;
    private boolean direct;

    private final long[] key = new long[SLOTS];
    final DataLayer[] layer = new DataLayer[SLOTS];
    private final boolean[] own = new boolean[SLOTS];
    private final byte[] mode = new byte[SLOTS];
    private final LevelChunkSection[] blocks = new LevelChunkSection[SLOTS];
    private final LightChunk[] chunk = new LightChunk[SLOTS];
    final boolean[] lightOn = new boolean[SLOTS];
    private final int[] marks = new int[SLOTS];
    private final int[] used = new int[SLOTS];
    private int usedCount;

    /** Chunks of this run, 16 x 16 columns direct mapped like the sections. */
    private final long[] colKey = new long[256];
    private final LightChunk[] colChunk = new LightChunk[256];

    LightRun(EngineAccess engine) {
        this.engine = engine;
        this.storage = (StorageAccess) engine.antimatter$storage();
        this.map = this.storage.antimatter$updating();
        this.changed = this.storage.antimatter$changed();
        this.affected = this.storage.antimatter$affected();
        this.lightColumns = this.storage.antimatter$lightColumns();
        this.chunks = engine.antimatter$chunkSource();
        this.decreases = engine.antimatter$decreaseQueue();
        this.increases = engine.antimatter$increaseQueue();
        java.util.Arrays.fill(this.key, EMPTY);
        java.util.Arrays.fill(this.colKey, EMPTY);
    }

    /** A run stopped at its deadline; the next step continues exactly where it stopped. */
    public static final int PAUSED = -2;
    /** A run failed: this part is off for the session and vanilla's code finishes the run. */
    public static final int FAILED = -1;

    /** Node checks of a run split over several steps, in the set's order, and the next one to make. */
    private long[] pendingChecks;
    private int pendingIndex;
    /** Updates counted so far by a paused run. */
    private int partial;
    /** light.engine.remesh: writes record their section here; the marks come from a diff when the run publishes. */
    private boolean diffMarks;
    private final it.unimi.dsi.fastutil.longs.LongOpenHashSet written = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private final boolean[] mark = new boolean[27];
    private static final int WRITTEN = 1 << 31;

    /** Whether vanilla would do anything in this run besides publishing (node checks or queued entries). */
    public final boolean hasWork() {
        return this.pendingChecks != null || !this.engine.antimatter$nodesToCheck().isEmpty() || !this.decreases.isEmpty()
                || !this.increases.isEmpty();
    }

    /**
     * One engine's runLightUpdates: node checks, decreases, increases, then vanilla's own publishing steps (chunk
     * cache reset, queued sections, map swap and remesh notices). With a deadline (System.nanoTime) the run may stop
     * between two steps and return {@link #PAUSED} without publishing; the next call continues exactly there (the
     * remaining checks first, then the queues), so a run split over calls makes vanilla's steps in vanilla's order.
     * Returns the updates made (vanilla's count), or {@link #FAILED} after a failure (the part is off, vanilla finishes).
     */
    public final int step(long deadline) {
        this.level = this.chunks.getLevel();
        this.direct = LightEngines.directStates() && true;
        this.diffMarks = !(this.chunks instanceof net.minecraft.server.level.ServerChunkCache) && LightEngines.remeshActive();
        int n;
        try {
            this.begin();
            n = this.process(deadline);
        } catch (Throwable t) {
            this.fail(t);
            this.markWritten(true);
            if (this.pendingChecks != null) {
                // vanilla checks what is left (the one that failed again too)
                LongOpenHashSet toCheck = this.engine.antimatter$nodesToCheck();
                for (int i = Math.max(0, this.pendingIndex - 1); i < this.pendingChecks.length; i++) {
                    toCheck.add(this.pendingChecks[i]);
                }
                this.pendingChecks = null;
            }
            this.partial = 0;
            return FAILED;
        } finally {
            this.forget();
        }
        if (n == PAUSED) {
            return PAUSED;
        }
        this.markWritten(false);
        this.engine.antimatter$clearChunkCache();
        this.storage.antimatter$markNewInconsistencies((net.minecraft.world.level.lighting.LightEngine<?, ?>) (Object) this.engine);
        this.storage.antimatter$swapSectionMap();
        return n;
    }

    /**
     * light.engine.remesh: the sections this run wrote are compared with the published light (the map readers see
     * until the swap), and only the sections whose 16x16x16 blocks plus one-block shell hold a changed value are marked,
     * by vanilla's own rule ({@code SectionPos.aroundAndAtBlockPos}) applied to each changed value. Vanilla marks around
     * every write, so this is a subset of its marks that still holds every section whose mesh can read a change. A
     * section without published light (new) marks all its neighbours; so does every written section after a failure.
     */
    private void markWritten(boolean all) {
        if (this.written.isEmpty()) {
            return;
        }
        DataLayerStorageMap<?> visible = this.storage.antimatter$visible();
        for (it.unimi.dsi.fastutil.longs.LongIterator it = this.written.iterator(); it.hasNext(); ) {
            long k = it.nextLong();
            DataLayer before = all ? null : visible.getLayer(k);
            DataLayer now = all ? null : this.map.getLayer(k);
            java.util.Arrays.fill(this.mark, before == null || now == null);
            if (before != null && now != null && before != now) {
                LayerDataAccess b = (LayerDataAccess) before;
                LayerDataAccess a = (LayerDataAccess) now;
                LightRemesh.markChanges(b.antimatter$raw(), b.antimatter$fill(), a.antimatter$raw(), a.antimatter$fill(), this.mark);
            }
            for (int i = 0; i < 27; i++) {
                if (this.mark[i]) {
                    this.affected.add(SectionPos.offset(k, i / 9 - 1, (i / 3) % 3 - 1, i % 3 - 1));
                }
            }
        }
        this.written.clear();
    }

    /**
     * Vanilla's runLightUpdates up to publishing: every node check in the set's order, then every queued decrease,
     * then every queued increase (an increase from emission first raises the stored value; an entry whose level no
     * longer matches the stored one is dropped), through vanilla's own queues. Stops at the deadline (PAUSED).
     *
     * <p>Each of the three loops is its own method. One method holding all of them, with both engines' propagation
     * inlined, compiled to about 85 kB of machine code, and every rarely taken branch reached for the first time
     * (the first pause at a deadline, the first new chunk's sky sources) threw the whole of it away and compiled it
     * again: ten times, about 8 s of optimizing compiler time, in the first minute of fresh terrain. Separate loops
     * are compiled, and recompiled, one at a time.
     */
    private int process(long deadline) {
        boolean timed = deadline != Long.MAX_VALUE;
        LongOpenHashSet toCheck = this.engine.antimatter$nodesToCheck();
        if (this.pendingChecks == null && !toCheck.isEmpty()) {
            if (timed) {
                // the set's order, kept in an array so a pause can continue with the rest
                this.pendingChecks = toArray(toCheck);
                this.pendingIndex = 0;
            } else {
                this.checkAll(toCheck);
            }
            toCheck.clear();
            toCheck.trim(512);
        }
        if (this.pendingChecks != null && !this.runChecks(deadline)) {
            return PAUSED;
        }
        int n = this.partial;
        this.partial = 0;
        n = this.runDecreases(n, timed, deadline);
        if (n == PAUSED) {
            return PAUSED;
        }
        return this.runIncreases(n, timed, deadline);
    }

    private static long[] toArray(LongOpenHashSet set) {
        long[] a = new long[set.size()];
        int i = 0;
        for (LongIterator it = set.iterator(); it.hasNext(); ) {
            a[i++] = it.nextLong();
        }
        return a;
    }

    /** Every node check of a run without a deadline, in the set's order. */
    private void checkAll(LongOpenHashSet toCheck) {
        for (LongIterator it = toCheck.iterator(); it.hasNext(); ) {
            this.checkNode(it.nextLong());
        }
    }

    /** The remaining node checks of a run split over steps; false: stopped at the deadline. */
    private boolean runChecks(long deadline) {
        long[] a = this.pendingChecks;
        while (this.pendingIndex < a.length) {
            this.checkNode(a[this.pendingIndex++]);
            if ((this.pendingIndex & 63) == 0 && this.pendingIndex < a.length && System.nanoTime() > deadline) {
                return false;
            }
        }
        this.pendingChecks = null;
        return true;
    }

    /** Every queued decrease; returns the running count, or PAUSED (count kept in partial). */
    private int runDecreases(int n, boolean timed, long deadline) {
        while (!this.decreases.isEmpty()) {
            long p = this.decreases.dequeueLong();
            long entry = this.decreases.dequeueLong();
            this.propagateDecrease(p, entry);
            n++;
            if (timed && (n & 255) == 0 && System.nanoTime() > deadline && !(this.decreases.isEmpty() && this.increases.isEmpty())) {
                this.partial = n;
                return PAUSED;
            }
        }
        return n;
    }

    /** Every queued increase; returns the running count, or PAUSED (count kept in partial). */
    private int runIncreases(int n, boolean timed, long deadline) {
        while (!this.increases.isEmpty()) {
            long p = this.increases.dequeueLong();
            long entry = this.increases.dequeueLong();
            int x = BlockPos.getX(p);
            int y = BlockPos.getY(p);
            int z = BlockPos.getZ(p);
            int s = this.slotOf(x, y, z);
            if (this.layer[s] == null) {
                this.storage.antimatter$getStoredLevel(p); // vanilla's lookup, and its failure, for a section without light data
            }
            int stored = this.get(s, x, y, z);
            int from = QueueEntry.getFromLevel(entry);
            if (QueueEntry.isIncreaseFromEmission(entry) && stored < from) {
                this.set(s, x, y, z, from);
                stored = from;
            }
            if (stored == from) {
                this.propagateIncrease(p, x, y, z, entry, stored);
            }
            n++;
            if (timed && (n & 255) == 0 && System.nanoTime() > deadline && !this.increases.isEmpty()) {
                this.partial = n;
                return PAUSED;
            }
        }
        return n;
    }

    abstract void checkNode(long p);

    abstract void propagateDecrease(long p, long entry);

    abstract void propagateIncrease(long p, int x, int y, int z, long entry, int level);

    /**
     * The engine's propagateLightSources for a newly lit chunk; false: not covered here (vanilla's code runs). After
     * a failure this part is off and vanilla's code runs the chunk again from the start (its writes repeat the same
     * values).
     */
    public boolean propagateSources(net.minecraft.world.level.ChunkPos pos, net.minecraft.world.level.lighting.ChunkSkyLightSources empty) {
        return false;
    }

    /** Called at the start of each run with work, before the first node check. */
    void begin() {
    }

    /** Whether this part runs now (its feature line is on and nothing stepped it aside). */
    public abstract boolean active();

    /** A run failed: this part is off for the session, vanilla finishes the run with what is left in the queues. */
    public abstract void fail(Throwable t);

    /** Drops every reference the run took (chunks, sections, layers), so nothing outlives the run. */
    private void forget() {
        for (int i = 0; i < this.usedCount; i++) {
            int s = this.used[i];
            this.key[s] = EMPTY;
            this.layer[s] = null;
            this.blocks[s] = null;
            this.chunk[s] = null;
        }
        this.usedCount = 0;
        java.util.Arrays.fill(this.colKey, EMPTY);
        java.util.Arrays.fill(this.colChunk, null);
        this.level = null;
    }

    /** The table slot of a section, filled on first use in this run. */
    final int slot(int sx, int sy, int sz) {
        int s = (sx & 15) | (sz & 15) << 4 | (sy & 15) << 8;
        long k = SectionPos.asLong(sx, sy, sz);
        if (this.key[s] != k) {
            this.fill(s, k, sx, sy, sz);
        }
        return s;
    }

    /** The table slot of the section holding a block. */
    final int slotOf(int x, int y, int z) {
        return this.slot(x >> 4, y >> 4, z >> 4);
    }

    /** Vanilla's storingLightForSection, by section coordinates. */
    final boolean storing(int sx, int sy, int sz) {
        return this.layer[this.slot(sx, sy, sz)] != null;
    }

    /** The chunk vanilla's getChunkForLighting gives for a column in this run. */
    final LightChunk chunkFor(int cx, int cz) {
        return this.chunkAt(cx, cz);
    }

    private boolean compareLayer(int s) {
        if (this.marks[s] != 0) return (this.marks[s] & WRITTEN) != 0;
        long key = this.key[s];
        return !this.storage.antimatter$removing().contains(key) && !this.storage.antimatter$queued().containsKey(key);
    }

    private void fill(int s, long k, int sx, int sy, int sz) {
        if (this.key[s] == EMPTY) {
            this.used[this.usedCount++] = s;
        }
        this.key[s] = k;
        this.layer[s] = this.map.getLayer(k);
        this.own[s] = false;
        this.marks[s] = 0;
        this.lightOn[s] = this.lightColumns.contains(SectionPos.getZeroNode(k));
        this.blocks[s] = null;
        LightChunk c = this.chunkAt(sx, sz);
        this.chunk[s] = c;
        if (c == null) {
            this.mode[s] = NO_CHUNK;
            return;
        }
        this.mode[s] = GENERIC;
        if (this.direct) {
            ChunkAccess a = directChunk(c);
            if (a != null) {
                int idx = a.getSectionIndexFromSectionY(sy);
                LevelChunkSection[] sections = a.getSections();
                if (idx >= 0 && idx < sections.length) {
                    this.blocks[s] = sections[idx];
                    this.mode[s] = DIRECT;
                }
            }
        }
    }

    /**
     * A chunk whose getBlockState inside the build height is exactly "the section's palette, or air when the section
     * holds only air": vanilla's LevelChunk (outside the debug world) and ProtoChunk, and an ImposterProtoChunk around a
     * LevelChunk (it asks the wrapped chunk). Any other chunk class takes its own getBlockState.
     */
    private static ChunkAccess directChunk(LightChunk c) {
        Class<?> k = c.getClass();
        if (k == LevelChunk.class || k == ProtoChunk.class) {
            return (ChunkAccess) c;
        }
        if (k == ImposterProtoChunk.class) {
            LevelChunk w = ((ImposterProtoChunk) c).getWrapped();
            return w.getClass() == LevelChunk.class ? w : null;
        }
        return null;
    }

    private LightChunk chunkAt(int cx, int cz) {
        int s = (cx & 15) | (cz & 15) << 4;
        long k = ChunkPos.pack(cx, cz);
        if (this.colKey[s] != k) {
            this.colKey[s] = k;
            this.colChunk[s] = this.chunks.getChunkForLighting(cx, cz);
        }
        return this.colChunk[s];
    }

    /** Vanilla's LightEngine.getState: bedrock where no chunk is loaded. */
    final BlockState state(int s, int x, int y, int z) {
        byte m = this.mode[s];
        if (m == DIRECT) {
            LevelChunkSection section = this.blocks[s];
            return section.hasOnlyAir() ? AIR : section.getBlockState(x & 15, y & 15, z & 15);
        }
        if (m == NO_CHUNK) {
            return BEDROCK;
        }
        return this.chunk[s].getBlockState(this.statePos.set(x, y, z));
    }

    /** Vanilla's getOpacity. */
    final int opacity(BlockState state, int x, int y, int z) {
        return Math.max(1, state.getLightDampening());
    }

    /** Vanilla's LightEngine.isEmptyShape. */
    static boolean emptyShape(BlockState state) {
        return !state.canOcclude() || !state.useShapeForLightOcclusion();
    }

    /** Vanilla's shapeOccludes; both shapes empty (the usual case) answers without building them, as vanilla's does. */
    final boolean occludes(long from, BlockState fromState, long to, BlockState toState, Direction dir) {
        if (emptyShape(fromState) && emptyShape(toState)) {
            return false;
        }
        return this.engine.antimatter$shapeOccludes(fromState, toState, dir);
    }

    final int get(int s, int x, int y, int z) {
        return this.layer[s].get(x & 15, y & 15, z & 15);
    }

    /**
     * Vanilla's setStoredLevel: the first write of a cycle copies the layer (copy on write, through the map as
     * vanilla), the value goes in, and the sections whose mesh can read it go into the remesh set (vanilla's
     * {@code SectionPos.aroundAndAtBlockPos}), each at most once per run from here.
     */
    final void set(int s, int x, int y, int z, int value) {
        if (!this.own[s]) {
            long k = this.key[s];
            this.layer[s] = this.changed.add(k) ? this.map.copyDataLayer(k) : this.map.getLayer(k);
            this.own[s] = true;
        }
        int lx = x & 15;
        int ly = y & 15;
        int lz = z & 15;
        this.layer[s].set(lx, ly, lz, value);
        if (this.diffMarks && this.compareLayer(s)) {
            int w = this.marks[s];
            if ((w & WRITTEN) == 0) {
                this.written.add(this.key[s]);
                this.marks[s] = w | WRITTEN;
            }
            return;
        }
        int dx0 = lx == 0 ? -1 : 0;
        int dx1 = lx == 15 ? 1 : 0;
        int dy0 = ly == 0 ? -1 : 0;
        int dy1 = ly == 15 ? 1 : 0;
        int dz0 = lz == 0 ? -1 : 0;
        int dz1 = lz == 15 ? 1 : 0;
        int m = this.marks[s];
        if ((dx0 | dx1 | dy0 | dy1 | dz0 | dz1) == 0) {
            if ((m & (1 << 13)) == 0) {
                this.affected.add(this.key[s]);
                this.marks[s] = m | 1 << 13;
            }
            return;
        }
        long k = this.key[s];
        for (int dx = dx0; dx <= dx1; dx++) {
            for (int dy = dy0; dy <= dy1; dy++) {
                for (int dz = dz0; dz <= dz1; dz++) {
                    int bit = 1 << ((dx + 1) * 9 + (dy + 1) * 3 + dz + 1);
                    if ((m & bit) == 0) {
                        this.affected.add(SectionPos.offset(k, dx, dy, dz));
                        m |= bit;
                    }
                }
            }
        }
        this.marks[s] = m;
    }

    final void enqueueDecrease(long pos, long entry) {
        this.decreases.enqueue(pos);
        this.decreases.enqueue(entry);
    }

    final void enqueueIncrease(long pos, long entry) {
        this.increases.enqueue(pos);
        this.increases.enqueue(entry);
    }
}
