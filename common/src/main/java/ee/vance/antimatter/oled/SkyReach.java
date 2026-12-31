package ee.vance.antimatter.oled;

import ee.vance.antimatter.mixin.oledthings.SectionOcclusionGraphSkyAccess;
import ee.vance.antimatter.mixin.oledthings.ViewAreaSkyAccess;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Set;

/**
 * Where a sight line from the camera can go through the terrain drawn this frame (render thread).
 *
 * <p>A flood fill over blocks from the camera's block ({@link OpenFill}), through every block that is not a full
 * opaque cube ({@code isSolidRender}, the rule vanilla's section visibility uses). Any straight line from the eye
 * stays in that set until it meets a full opaque cube, and it meets it through a face bordering the set, which the
 * section mesh always draws. A block is trusted only where its section is drawn this frame (vanilla's graph reached
 * it, compiled) and its mesh is current (no block change since the rebuild that made it); anything else ends the
 * fill without a proof, as does leaving the world (the sky or the void), an unloaded chunk, going further than
 * {@link #MAX_DIST} or filling more than {@link #MAX_BLOCKS} blocks.
 *
 * <p>The fill runs in slices of at most {@link #SLICE_NS} per frame into a second set; until it finishes there is no
 * proof (everything draws). A finished fill is published only if every section it read still has the same mesh,
 * change number and place in the drawn set, and the camera's block is inside it. A published proof holds for any
 * camera block inside the set and any view direction, and is kept while those inputs stay the same.
 */
final class SkyReach {
    static final int MAX_BLOCKS = 64_000;
    static final int MAX_DIST = 160;
    static final long SLICE_NS = 250_000;
    /** Frames that found open sky above the camera and started no fill (stats). */
    long openSky;

    /**
     * Render thread time one frame may give the fill: 3% of the measured frame interval, between 20 us and
     * {@link #SLICE_NS}, so a fast frame is never doubled by a fill (a fill only takes more frames to finish).
     */
    static long sliceNs() {
        double interval = ee.vance.antimatter.frame.FrameTimeline.interval();
        if (!(interval > 0)) {
            return SLICE_NS;
        }
        return Math.max(20_000L, Math.min(SLICE_NS, (long) (interval * 0.03)));
    }

    // ---- published result
    boolean valid;
    boolean skyVisible = true;
    boolean cloudsVisible = true;
    boolean complete;
    int filled;
    int sectionsRead;
    /** Wall time from the start of the last finished fill to its end, and the frames (slices) it took. */
    long lastNs;
    int lastSlices;
    private int slices;
    /** Fills finished (stats). */
    long fills;
    String why = "";
    private BlockBits blocks = new BlockBits();
    private ArrayList<RenderSection> sections = new ArrayList<>();
    private ArrayList<Object> sectionCompiled = new ArrayList<>();
    private LongArrayList sectionSeq = new LongArrayList();
    /** Sections read while wholly outside the view (their meshes may be stale): valid while they stay out of view. */
    private ArrayList<RenderSection> farSections = new ArrayList<>();
    private LongArrayList farSeq = new LongArrayList();

    // ---- the fill in progress (swapped with the published lists when it is used)
    private BlockBits work = new BlockBits();
    private ArrayList<RenderSection> workSections = new ArrayList<>();
    private ArrayList<Object> workCompiled = new ArrayList<>();
    private LongArrayList workSeq = new LongArrayList();
    private ArrayList<RenderSection> workFar = new ArrayList<>();
    private LongArrayList workFarSeq = new LongArrayList();
    private boolean filling;
    /** This frame's culling frustum (sections wholly outside it are not seen this frame, whatever their mesh). */
    private net.minecraft.client.renderer.culling.Frustum frustum;
    private long fillStart;
    private Object fillState;
    private float fillCloud;
    private ClientLevel fillLevel;
    private ViewArea fillArea;
    private int[] sectionStamp = new int[0];
    private byte[] sectionOk = new byte[0];
    private int sectionGen;
    /** Why the last block the fill could not trust was not trusted (stats). */
    String untrusted = "";

    // ---- what the published result read
    /** Section changes anywhere (dirty, moved, task made, mesh published) and the frustum when the result was last checked. */
    private long keyChanges = -1;
    private final org.joml.Matrix4f keyMatrix = new org.joml.Matrix4f();
    private double keyFx = Double.NaN;
    private double keyFy = Double.NaN;
    private double keyFz = Double.NaN;
    private double keyCamX = Double.NaN;
    private double keyCamY = Double.NaN;
    private double keyCamZ = Double.NaN;
    private ViewArea keyArea;
    private Object keyState;
    private int keySize = -1;
    private float keyCloud = Float.NaN;
    private ClientLevel keyLevel;

    /** Retry pacing after a fill that gave up: the same failure would cost the same again. */
    private long retryAfter;
    private long failedAtSection = Long.MIN_VALUE;
    private long retryAfterAnywhere;

    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final OpenFill openFill = new OpenFill();
    private final LevelWorld world = new LevelWorld();

    // ---- vanilla graph internals (package-private types, read reflectively once)
    private static MethodHandle storageOf;
    private static MethodHandle renderSectionsOf;
    private static MethodHandle nodeMapOf;
    private static MethodHandle nodesOf;
    private static MethodHandle sectionOfNode;
    private Set<?> drawnSet;
    private Object[] nodes;
    private Object cachedState;
    private Set<?> cachedDrawn;
    private Object[] cachedNodes;

    static void init() throws Throwable {
        if (storageOf != null) {
            return;
        }
        MethodHandles.Lookup l = MethodHandles.lookup();
        Class<?> state = Class.forName("net.minecraft.client.renderer.SectionOcclusionGraph$GraphState");
        Class<?> storage = Class.forName("net.minecraft.client.renderer.SectionOcclusionGraph$GraphStorage");
        Class<?> map = Class.forName("net.minecraft.client.renderer.SectionOcclusionGraph$SectionToNodeMap");
        Class<?> node = Class.forName("net.minecraft.client.renderer.SectionOcclusionGraph$Node");
        Method m = state.getDeclaredMethod("storage");
        m.setAccessible(true);
        Field rs = storage.getDeclaredField("renderSections");
        rs.setAccessible(true);
        Field nm = storage.getDeclaredField("sectionToNodeMap");
        nm.setAccessible(true);
        Field ns = map.getDeclaredField("nodes");
        ns.setAccessible(true);
        Field sec = node.getDeclaredField("section");
        sec.setAccessible(true);
        MethodType oo = MethodType.methodType(Object.class, Object.class);
        renderSectionsOf = l.unreflectGetter(rs).asType(oo);
        nodeMapOf = l.unreflectGetter(nm).asType(oo);
        nodesOf = l.unreflectGetter(ns).asType(oo);
        sectionOfNode = l.unreflectGetter(sec).asType(oo);
        storageOf = l.unreflect(m).asType(oo);
    }

    /** A new graph is being built or waits to be applied: the drawn list and the graph may disagree this frame. */
    static boolean unstable(SectionOcclusionGraph graph) {
        SectionOcclusionGraphSkyAccess g = (SectionOcclusionGraphSkyAccess) graph;
        if (g.antimatter$oledNeedsFull() || g.antimatter$oledNeedsFrustum().get()) {
            return true;
        }
        var task = g.antimatter$oledFullTask();
        return task != null && !task.isDone();
    }

    void invalidate() {
        keyChanges = -1;
        valid = false;
        skyVisible = true;
        cloudsVisible = true;
        complete = false;
        keyState = null;
        if (filling) {
            filling = false;
            openFill.abort();
        }
    }

    /** Brings the result up to date for this frame (after setupRender and compileSections). */
    void update(ClientLevel level, ViewArea area, SectionOcclusionGraph graph, double camX, double camY, double camZ, float cloudY,
                net.minecraft.client.renderer.culling.Frustum frustum) throws Throwable {
        this.frustum = frustum;
        Object state = ((SectionOcclusionGraphSkyAccess) graph).antimatter$oledCurrent().get();
        if (state == null || area == null || area.sections == null) {
            invalidate();
            why = "no graph";
            return;
        }
        if (state != cachedState) {
            // A graph state's storage, its drawn set and its node array are final fields: read once per state.
            Object storage = storageOf.invoke(state);
            cachedDrawn = (Set<?>) renderSectionsOf.invoke(storage);
            cachedNodes = (Object[]) nodesOf.invoke(nodeMapOf.invoke(storage));
            cachedState = state;
        }
        Set<?> drawn = cachedDrawn;
        drawnSet = drawn;
        nodes = cachedNodes;
        try {
            int bx = Mth.floor(camX);
            int by = Mth.floor(camY);
            int bz = Mth.floor(camZ);
            long changes = OledSection.SEQ.get() + OledSection.COUNTS.get(2) + OledDirt.events;
            if (valid && level == keyLevel && area == keyArea && state == keyState && drawn.size() == keySize && sameFloat(cloudY, keyCloud)
                    && changes == keyChanges && camX == keyCamX && camY == keyCamY && camZ == keyCamZ && sameFrustum()) {
                // Nothing the last check read can differ: no section anywhere was dirtied, moved, given a task or a new
                // mesh, the graph and the camera and the frustum are the same. No walk over the fill's sections.
                return;
            }
            if (valid && level == keyLevel && area == keyArea && sameFloat(cloudY, keyCloud) && blocks.contains(bx, by, bz)
                    && unchanged(sections, sectionCompiled, sectionSeq, state != keyState || drawn.size() != keySize)
                    && farStillOut(farSections, farSeq)) {
                keyState = state;
                keySize = drawn.size();
                remember(changes, camX, camY, camZ);
                return; // the camera is inside the same filled set and nothing the fill read has changed
            }
            keyChanges = -1;
            // no proof until a fill for this frame's camera finishes
            valid = false;
            skyVisible = true;
            cloudsVisible = true;
            complete = false;
            if (!filling) {
                if (by >= level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, bx, bz)) {
                    // Nothing but air above the camera up to the build limit: a straight line up reaches the sky, so no
                    // fill can prove it hidden. Flying in the open no longer starts a fill at every new block.
                    why = "open sky above the camera";
                    openSky++;
                    return;
                }
                long section = SectionPos.asLong(bx >> 4, by >> 4, bz >> 4);
                long now = System.nanoTime();
                if (now < retryAfter && (section == failedAtSection || now < retryAfterAnywhere)) {
                    return; // a fill that gave up here a moment ago would give up again
                }
                beginFill(level, area, state, drawn.size(), cloudY, bx, by, bz);
                if (!filling) {
                    return;
                }
            }
            if (level != fillLevel || area != fillArea || state != fillState || !sameFloat(cloudY, fillCloud)) {
                filling = false;
                openFill.abort(); // the world or the graph changed under it: start over next frame
                return;
            }
            prepareWorld(level, area);
            slices++;
            int r = openFill.step(world, sliceNs());
            endWorld();
            if (r == OpenFill.RUNNING) {
                return;
            }
            filling = false;
            finish(r, level, area, state, drawn.size(), cloudY, bx, by, bz);
        } finally {
            drawnSet = null;
            nodes = null;
        }
    }

    private void beginFill(ClientLevel level, ViewArea area, Object state, int size, float cloudY, int bx, int by, int bz) throws Throwable {
        workSections.clear();
        workCompiled.clear();
        workSeq.clear();
        workFar.clear();
        workFarSeq.clear();
        int n = area.sections.length;
        if (sectionStamp.length < n) {
            sectionStamp = new int[n];
            sectionOk = new byte[n];
        }
        if (++sectionGen == Integer.MAX_VALUE) {
            java.util.Arrays.fill(sectionStamp, 0);
            sectionGen = 1;
        }
        fillLevel = level;
        fillArea = area;
        fillState = state;
        fillCloud = cloudY;
        fillStart = System.nanoTime();
        slices = 1;
        prepareWorld(level, area);
        int r = openFill.begin(world, bx, by, bz, work, MAX_BLOCKS, MAX_DIST);
        endWorld();
        if (r == OpenFill.RUNNING) {
            filling = true;
            return;
        }
        finish(r, level, area, state, size, cloudY, bx, by, bz);
    }

    private void prepareWorld(ClientLevel level, ViewArea area) {
        world.level = level;
        world.area = area;
        world.minY = level.getMinBuildHeight();
        world.maxY = level.getMaxBuildHeight();
        world.chunk = null;
        world.chunkX = Integer.MIN_VALUE;
        world.chunkZ = Integer.MIN_VALUE;
        world.error = null;
    }

    private void endWorld() throws Throwable {
        world.level = null;
        world.chunk = null;
        if (world.error != null) {
            Throwable t = world.error;
            world.error = null;
            filling = false;
            throw t;
        }
    }

    /** A fill ended: publish it if nothing it read changed and the camera is inside it. */
    private void finish(int r, ClientLevel level, ViewArea area, Object state, int size, float cloudY, int bx, int by, int bz) throws Throwable {
        lastNs = System.nanoTime() - fillStart;
        lastSlices = slices;
        fills++;
        why = openFill.why;
        if (r == OpenFill.GAVE_UP && (why.contains("trusted") || why.contains("not drawn or not current"))) {
            why = why + ": " + untrusted;
        }
        filled = work.size();
        sectionsRead = workSections.size();
        if (r == OpenFill.GAVE_UP) {
            long now = System.nanoTime();
            failedAtSection = SectionPos.asLong(bx >> 4, by >> 4, bz >> 4);
            retryAfter = now + 1_000_000_000L;
            // a big cave: moving on does not make the next fill cheaper, so even a new section waits a little
            retryAfterAnywhere = now + 250_000_000L;
            return;
        }
        if (!work.contains(bx, by, bz) || !unchanged(workSections, workCompiled, workSeq, false) || !farStillOut(workFar, workFarSeq)) {
            why = "camera or meshes changed while filling";
            return; // a new fill starts next frame
        }
        // publish: swap the fill's set and lists with the old ones
        BlockBits b = blocks;
        blocks = work;
        work = b;
        ArrayList<RenderSection> s = sections;
        sections = workSections;
        workSections = s;
        ArrayList<Object> c = sectionCompiled;
        sectionCompiled = workCompiled;
        workCompiled = c;
        LongArrayList q = sectionSeq;
        sectionSeq = workSeq;
        workSeq = q;
        ArrayList<RenderSection> f = farSections;
        farSections = workFar;
        workFar = f;
        LongArrayList fq = farSeq;
        farSeq = workFarSeq;
        workFarSeq = fq;
        keyLevel = level;
        keyArea = area;
        keyState = state;
        keySize = size;
        keyCloud = cloudY;
        valid = true;
        if (r != OpenFill.SEALED) {
            return; // a line can leave: the sky may show (published so the camera can move inside without a new fill)
        }
        boolean cloudsReached = false;
        if (!Float.isNaN(cloudY)) {
            // any open block in the cloud layer: per section first, then per block in the band
            int lo = Mth.floor(cloudY - 2.0);
            int hi = Mth.ceil(cloudY + 6.0);
            var keys = blocks.sections();
            for (int i = 0; i < keys.size() && !cloudsReached; i++) {
                long k = keys.getLong(i);
                int sy = SectionPos.y(k);
                if ((sy << 4) + 15 < lo || (sy << 4) > hi) {
                    continue;
                }
                int sx = SectionPos.x(k) << 4;
                int sz = SectionPos.z(k) << 4;
                for (int y = Math.max(lo, sy << 4); y <= Math.min(hi, (sy << 4) + 15) && !cloudsReached; y++) {
                    for (int x = sx; x < sx + 16 && !cloudsReached; x++) {
                        for (int z = sz; z < sz + 16 && !cloudsReached; z++) {
                            cloudsReached = blocks.contains(x, y, z);
                        }
                    }
                }
            }
        }
        skyVisible = false;
        cloudsVisible = cloudsReached;
        complete = true;
    }

    private void remember(long changes, double camX, double camY, double camZ) {
        if (frustum == null) {
            keyChanges = -1;
            return;
        }
        var f = (ee.vance.antimatter.mixin.oledthings.FrustumSkyAccess) frustum;
        keyChanges = changes;
        keyMatrix.set(f.antimatter$oledMatrix());
        keyFx = f.antimatter$oledCamX();
        keyFy = f.antimatter$oledCamY();
        keyFz = f.antimatter$oledCamZ();
        keyCamX = camX;
        keyCamY = camY;
        keyCamZ = camZ;
    }

    /** This frame's frustum culls exactly as the one the last check used (same matrix, same camera offset). */
    private boolean sameFrustum() {
        if (frustum == null) {
            return false;
        }
        var f = (ee.vance.antimatter.mixin.oledthings.FrustumSkyAccess) frustum;
        return f.antimatter$oledCamX() == keyFx && f.antimatter$oledCamY() == keyFy && f.antimatter$oledCamZ() == keyFz
                && f.antimatter$oledMatrix().equals(keyMatrix);
    }

    private static boolean sameFloat(float a, float b) {
        return Float.floatToIntBits(a) == Float.floatToIntBits(b);
    }

    /** Every section in the lists still holds the same mesh, has no newer change and (if the graph moved) is still drawn. */
    private boolean unchanged(ArrayList<RenderSection> secs, ArrayList<Object> compiled, LongArrayList seqs, boolean graphMoved) throws Throwable {
        for (int i = 0, n = secs.size(); i < n; i++) {
            RenderSection s = secs.get(i);
            if (s.getCompiled() != compiled.get(i) || ((OledSection) s).antimatter$oledDirtySeq() != seqs.getLong(i) || s.isDirty()) {
                return false;
            }
            if (graphMoved && !drawn(s)) {
                return false;
            }
        }
        return true;
    }

    /** The section's box (a block of margin) lies wholly outside this frame's view: no sight line on screen enters it. */
    private boolean outOfView(RenderSection s) {
        if (frustum == null) {
            return false;
        }
        BlockPos o = s.getOrigin();
        return !((ee.vance.antimatter.mixin.oledthings.FrustumSkyAccess) frustum).antimatter$oledCube(o.getX() - 1, o.getY() - 1, o.getZ() - 1,
                o.getX() + 17, o.getY() + 17, o.getZ() + 17);
    }

    /** Sections read out of view: still out of view, or now current with no change since the fill read the world. */
    private boolean farStillOut(ArrayList<RenderSection> secs, LongArrayList seqs) throws Throwable {
        for (int i = 0, n = secs.size(); i < n; i++) {
            RenderSection s = secs.get(i);
            OledSection os = (OledSection) s;
            if (os.antimatter$oledDirtySeq() != seqs.getLong(i)) {
                return false; // the world changed there since the fill read it
            }
            if (!outOfView(s) && (s.isDirty() || os.antimatter$oledPublishedSeq() <= os.antimatter$oledDirtySeq() || !drawn(s))) {
                return false; // in view with a mesh that does not show the world the fill read
            }
        }
        return true;
    }

    private boolean drawn(RenderSection s) throws Throwable {
        if (s.getCompiled() == SectionRenderDispatcher.CompiledSection.UNCOMPILED) {
            untrusted = "uncompiled";
            return false;
        }
        int i = s.index;
        if (i < 0 || i >= nodes.length) {
            untrusted = "index outside the graph";
            return false;
        }
        Object node = nodes[i];
        if (node == null) {
            untrusted = "not in the graph";
            return false;
        }
        if (sectionOfNode.invoke(node) != s) {
            untrusted = "graph node of another section";
            return false;
        }
        if (!drawnSet.contains(node)) {
            untrusted = "graph node not drawn (" + drawnSet.size() + " drawn)";
            return false;
        }
        return true;
    }

    /** The section holding the block, if it is drawn this frame with a current mesh; null otherwise. */
    private RenderSection trusted(ViewArea area, int x, int y, int z) throws Throwable {
        RenderSection s = ((ViewAreaSkyAccess) area).antimatter$oledSectionAt(pos.set(x, y, z));
        if (s == null) {
            return null;
        }
        int idx = s.index;
        if (sectionStamp[idx] == sectionGen) {
            return sectionOk[idx] != 0 ? s : null;
        }
        sectionStamp[idx] = sectionGen;
        BlockPos o = s.getOrigin();
        OledSection os = (OledSection) s;
        boolean ok;
        if (o.getX() != (x & ~15) || o.getY() != (y & ~15) || o.getZ() != (z & ~15)) {
            ok = false;
            untrusted = "beyond the grid";
        } else if (s.isDirty()) {
            ok = false;
            untrusted = "section dirty";
        } else if (os.antimatter$oledPublishedSeq() <= os.antimatter$oledDirtySeq()) {
            ok = false;
            untrusted = "mesh older than the last change (" + os.antimatter$oledPublishedSeq() + " <= " + os.antimatter$oledDirtySeq() + ")";
        } else {
            ok = drawn(s);
        }
        if (!ok && outOfView(s)) {
            // not seen this frame whatever its mesh holds: classified by the world, valid while it stays out of view
            sectionOk[idx] = 1;
            workFar.add(s);
            workFarSeq.add(os.antimatter$oledDirtySeq());
            OledDirt.recorded();
            return s;
        }
        sectionOk[idx] = (byte) (ok ? 1 : 0);
        if (ok) {
            workSections.add(s);
            workCompiled.add(s.getCompiled());
            workSeq.add(os.antimatter$oledDirtySeq());
            OledDirt.recorded();
        }
        return ok ? s : null;
    }

    /** The game side of the fill: a block's class from the client level and its section's drawn, current mesh. */
    private final class LevelWorld implements OpenFill.World {
        ClientLevel level;
        ViewArea area;
        int minY;
        int maxY;
        LevelChunk chunk;
        int chunkX = Integer.MIN_VALUE;
        int chunkZ = Integer.MIN_VALUE;
        Throwable error;

        @Override
        public int at(int x, int y, int z) {
            if (y < minY || y >= maxY) {
                return ESCAPE;
            }
            int cx = x >> 4;
            int cz = z >> 4;
            if (cx != chunkX || cz != chunkZ) {
                chunkX = cx;
                chunkZ = cz;
                chunk = level.getChunkSource().getChunk(cx, cz, false);
            }
            if (chunk == null || chunk.isEmpty()) {
                return ESCAPE; // nothing drawn there
            }
            try {
                if (trusted(area, x, y, z) == null) {
                    return UNKNOWN;
                }
            } catch (Throwable t) {
                error = t;
                return UNKNOWN;
            }
            return isOpaque(level, x, y, z, chunk) ? WALL : OPEN;
        }
    }

    private boolean isOpaque(ClientLevel level, int x, int y, int z, LevelChunk chunk) {
        int si = level.getSectionIndex(y);
        LevelChunkSection[] secs = chunk.getSections();
        if (si < 0 || si >= secs.length) {
            return false;
        }
        LevelChunkSection sec = secs[si];
        if (sec == null || sec.hasOnlyAir()) {
            return false;
        }
        BlockState st = sec.getBlockState(x & 15, y & 15, z & 15);
        return st.isSolidRender(level, pos.set(x, y, z));
    }

    /** Some filled block lies in the section (valid only while {@link #complete}). */
    boolean reachedSection(int sx, int sy, int sz) {
        return blocks.anyIn(SectionPos.asLong(sx, sy, sz));
    }

    /** A block a sight line can pass through (valid only while {@link #complete}). */
    boolean open(int x, int y, int z) {
        return blocks.contains(x, y, z);
    }
}
