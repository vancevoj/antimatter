package ee.vance.antimatter.modern;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.lane.Lane;
import net.minecraft.client.renderer.DynamicGpuData;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.util.Util;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * What of the world is drawn, kept as plain numbers instead of being looked up for every section in every frame. The
 * game walks all sections in view and asks three hash maps about each; here a section writes its numbers down when its
 * mesh changes, and a frame only picks: sections in the picture (the game allows for more than two degrees of turning),
 * and of those the sides that can face the camera. The list is made with a little to spare and stays on the GPU: it is
 * drawn again until the eye moved half a block or turned one degree, or something in it changed.
 */
public final class SectionDraws {
    private static final ChunkSectionLayer[] LAYERS = ChunkSectionLayer.values();
    private static final int SOLID = ChunkSectionLayer.SOLID.ordinal(), CUTOUT = ChunkSectionLayer.CUTOUT.ordinal(), TRANSLUCENT = ChunkSectionLayer.TRANSLUCENT.ordinal();
    /** Content may stand out of its section (models reach up to a block over their edge), and the walking sway moves the eye a little. */
    private static final float OUT = 1.5F, SWAY = 0.3F;
    /** How far the eye may move (blocks), its view turn (radians) and the planes of the picture shift before the list is made anew. */
    private static final float MOVE = 0.5f, TURN = MOVE * 0.035F, SHIFT = MOVE;
    /** A gap of this many hidden faces is drawn along instead of starting another run. */
    private static final int GAP = 12, SKIP = 0;

    // ---- one row per section with a mesh
    /** With the layers a section has: some of its holes move with a texture (FaceOrder.moving). */
    private static final int MOVES = 1 << 8;
    private static final int X = 0, Y = 1, Z = 2, HAS = 3, SIDE0 = 4, SIDE = 4 + FaceOrder.SIDES * 4, CUT0 = SIDE0 + SIDE, WET0 = CUT0 + SIDE, ROW = WET0 + 11;
    private static final int HEAP = 0, FIRST = 1, BAKED = 2, FACES = 3, ENDS = 4, NEARS = ENDS + FaceOrder.SIDES, LOWS = NEARS + FaceOrder.SIDES, HIGHS = LOWS + FaceOrder.SIDES;
    private static final int W_HEAP = 0, W_FIRST = 1, W_BAKED = 2, W_COUNT = 3, W_INDEX = 4, W_START = 5, W_TYPE = 6, W_ABOVE = 7, W_FEWER = 8, W_LOW = 9, W_HIGH = 10;
    /** A section's box when its faces told nothing better: a block over every edge (FaceOrder.low). */
    private static final int ANY_LOW = 0x080808, ANY_HIGH = 0x989898;
    private static int[] rows = new int[ROW * 4096];
    private static long[] shownAt = new long[4096];
    private static int[] free = new int[4096];
    private static int rowCount, freeCount;
    /** Rows written since their places were last sent to the GPU. */
    private static int[] fresh = new int[256];
    private static boolean[] isFresh = new boolean[4096];
    private static int freshCount;
    /** By row: in which list it stands (counted), at which place of the game's order, and whether it never stood in any. */
    private static int[] inList = new int[4096], listAt = new int[4096];
    private static boolean[] unseen = new boolean[4096];
    private static int list = 1;
    /** What happened since the list was made: something in it is no longer as it was, or an old section came into view; or only new land came up. */
    private static boolean must, grown, stale;
    private static long made;
    /** New land may wait so long (ns) for the next list: many sections come up at once, and in its first moments one is as good as invisible. */
    private static final long WAIT = 5L * 1_000_000L;

    // ---- by the section's place in the view grid
    private static RenderSection[] known = new RenderSection[0];
    private static int[] rowOf = new int[0];
    private static boolean[] holds = new boolean[0];
    /** In which pick of the game's a section was in view last. */
    private static int[] inPick = new int[0];
    private static int pick;
    /** Of those in view: the sections with block entities to draw. */
    private static final ObjectArrayList<RenderSection> WITH_BLOCKS = new ObjectArrayList<>();

    // ---- the sections in view, in the game's order
    private static int[] seen = new int[8192], live = new int[8192];
    private static int[] sx = new int[8192], sy = new int[8192], sz = new int[8192];
    private static float[] dist = new float[8192], one = new float[8192];
    private static int seenCount, liveCount;
    /** The heaps (times three, plus the layer) in the order the sections in view first need them. */
    private static int[] heapOrder = new int[16];
    private static int heapsUsed;

    private static final ConcurrentLinkedQueue<RenderSection> TOUCHED = new ConcurrentLinkedQueue<>();
    private static final List<GpuBuffer> HEAPS = new ArrayList<>();
    private static volatile boolean picked = true;
    private static Object area;

    // ---- the lists on the GPU
    private static GpuBuffer commandBuffer, infoBuffer;
    /** For land behind land (Occlusion): the second step's commands, and whose faces each command draws. */
    private static GpuBuffer laterBuffer, whoBuffer;
    private static long whos;
    private static int opaqueCount;
    private static boolean twoSteps, secondSent;
    private static long commands;
    private static int commandRoom, commandCount;
    /**
     * Places (position, visibility, where its faces begin): first room for sections that fade in, whose numbers change in
     * every frame, then three for each row, one per layer, which stay as they are until the row changes.
     */
    private static long places;
    private static int fadeRoom = 256, placeRows, fadeCount;
    private static int[] fadeRow = new int[256];
    private static boolean allPlaces;
    private static final int PLACE = DynamicGpuData.CHUNK_SECTION_UBO_SIZE;
    private static ChunkSectionsToRender last;
    /** The game may not use indirect draws here: the same lists go out another way (PlainDraws). */
    private static boolean plain;
    /** For lists the CPU writes (Direct): the draws as the driver wants them, and the places as the shader looks them up, numbered anew for each list. */
    private static long directs, looks;
    private static int directRoom, lookRoom, placesUsed;
    private static final int LOOK = 32;
    private static int[] number = new int[0], numberOf = new int[0];
    /** Per draw the window its place is in; only with more places than one window holds. */
    private static int[] windows = new int[0];
    private static boolean manyWindows;
    private static int numbering;
    private static GpuBuffer lookBuffer;
    private static boolean direct;
    private static EnumMap<ChunkSectionLayer, List<ChunkSectionsToRender.GpuMultiDrawIndexedIndirect>> lastDraws, firstDraws, laterDraws;
    private static ChunkSectionsToRender.DrawIndirect later, whole;
    private static GpuBufferSlice lastInfos;
    private static final float[] lastKey = new float[16];
    private static double lastX, lastY, lastZ;
    private static int lastLargest, lastMode;
    private static boolean lastOrder, lastView, fading, tooLarge;

    // ---- numbers for /antimatter render
    private static final long[] why = new long[6];
    private static long frames, reused, faded, facesDrawn, facesAll, runs, sectionsIn, sectionsLeft;

    private SectionDraws() {
    }

    /** A section got another mesh, lost it, or its sorted order changed. Any thread. */
    public static void touch(RenderSection s) {
        // Nobody asks for the lists (switched off, or the game draws section by section): then all sections are read again when somebody does.
        if (!Feature.TERRAIN.on() && !everything || waiting.get() > 1 << 17) {
            missed = true;
            return;
        }
        waiting.incrementAndGet();
        TOUCHED.add(s);
    }

    private static final AtomicInteger waiting = new AtomicInteger();
    private static volatile boolean missed;

    /** Another world, or none: nothing here may keep the old one in memory. Render thread. */
    public static void forget() {
        for (; TOUCHED.poll() != null; ) waiting.decrementAndGet();
        area = tracker = gridOf = null;
        gridSections = null;
        ASKED.clear();
        known = new RenderSection[0];
        rowOf = new int[0];
        holds = new boolean[0];
        inPick = new int[0];
        GROUPS.clear();
        WITH_BLOCKS.clear();
        DIRTY.clear();
        HEAPS.clear();
        seenCount = liveCount = heapsUsed = 0;
        last = later = null;
        lastDraws = firstDraws = laterDraws = null;
        whole = null;
    }

    /** The game picked the sections in view anew. */
    public static void picked() {
        picked = true;
        picks++;
    }

    // ---- which of the sections in view have to be built anew
    /** Counts marks: a section became dirty that was not, or took the place of another. Game thread. */
    public static int marks;
    private static int picks, marksSeen = -1, picksSeen = -1;
    private static final ObjectArrayList<RenderSection> DIRTY = new ObjectArrayList<>();
    private static Object tracker;
    private static long walks, spared;

    /** The sections in view that wait to be built, in the game's order: looked for only when one was marked or the view changed. */
    public static ObjectArrayList<RenderSection> dirty(ObjectArrayList<RenderSection> all, SectionUpdateTracker t) {
        if (againGoesOn(againAsked != againSeen, againLeft, againShown)) again(all, t);
        if (!Feature.SECTION_LISTS.on()) return all;
        boolean moved = Fog.waiting();
        if (marks == marksSeen && picks == picksSeen && t == tracker && !moved) {
            spared++;
            return behind(DIRTY, t);
        }
        marksSeen = marks;
        picksSeen = picks;
        tracker = t;
        walks++;
        DIRTY.clear();
        for (int i = 0, n = all.size(); i < n; i++) {
            RenderSection s = all.get(i);
            SectionUpdateTracker.SectionDirtyState d = t.getDirtyState(s.getSectionNode());
            if (d == null || !d.isDirty()) continue;
            if (!(Fog.waits(s.getSectionNode()) && s.getSectionMesh() == CompiledSectionMesh.UNCOMPILED)) DIRTY.add(s);
        }
        return behind(DIRTY, t);
    }

    // ---- all land built anew while it stays in the picture
    /** How many sections are marked in one frame: each costs a copy of the blocks around it on the thread that asks. */
    private static final int AGAIN_SEEN = 24, AGAIN_REST = 4;
    private static volatile int againAsked;
    private static volatile boolean againShown = true;
    private static int againSeen, againLeft, againAt;
    private static boolean[] again = {};
    private static Object againGrid;

    /** Every section that has been built (or is being built) is built once more, those in view first. Unlike LevelExtractor.allChanged nothing vanishes meanwhile. Any thread. */
    public static void again() {
        againShown = false;
        againAsked++;
    }

    /** Whether nothing in view waits for {@link #again} any more. */
    public static boolean againDone() {
        return againShown;
    }

    /**
     * Whether {@link #again} has something to do in this frame. Also with nothing left to ask for as long as the view was not found ready: whoever has not
     * turned round since the world began has no land out of view, and a shader pack waited its five seconds for an answer that never came.
     */
    static boolean againGoesOn(boolean asked, int left, boolean shown) {
        return asked || left > 0 || !shown;
    }

    private static void again(ObjectArrayList<RenderSection> view, SectionUpdateTracker t) {
        LevelRenderer lr = net.minecraft.client.Minecraft.getInstance().levelRenderer;
        if (!(lr.viewArea() instanceof net.minecraft.client.renderer.ViewArea grid)) return;
        Object[] all = sectionsOf(grid);
        if (againAsked != againSeen || againGrid != grid) {
            againSeen = againAsked;
            againGrid = grid;
            again = new boolean[all.length];
            againLeft = 0;
            for (Object o : all) {
                if (!(o instanceof RenderSection s)) continue;
                SectionUpdateTracker.SectionDirtyState d = t.getDirtyState(s.getSectionNode());
                if (d == null || d.isDirty()) continue; // built anew anyway
                again[s.index] = true;
                againLeft++;
            }
        }
        int marked = 0;
        for (int i = 0, n = view.size(); i < n && marked < AGAIN_SEEN; i++) if (mark(view.get(i), t)) marked++;
        if (marked > 0 || !lr.hasRenderedAllSections()) return;
        againShown = true;
        // Nobody looks at the rest: a few whenever the builders have nothing else to do.
        if (!Feature.SECTION_LISTS.on()) return;
        for (int k = 0; k < all.length && marked < AGAIN_REST; k++) {
            againAt = (againAt + 1) % all.length;
            if (all[againAt] instanceof RenderSection s && mark(s, t)) {
                ASKED_AGAIN.add(s);
                marked++;
            }
        }
    }

    /** Sections out of view whose turn it is. */
    private static final ObjectArrayList<RenderSection> ASKED_AGAIN = new ObjectArrayList<>();

    private static boolean mark(RenderSection s, SectionUpdateTracker t) {
        if (s.index >= again.length || !again[s.index]) return false;
        again[s.index] = false;
        againLeft--;
        SectionUpdateTracker.SectionDirtyState d = t.getDirtyState(s.getSectionNode());
        if (d == null || d.isDirty()) return false;
        d.setDirty(false);
        return true;
    }

    private static final ObjectArrayList<RenderSection> ASKED = new ObjectArrayList<>();
    private static int cursor;

    /**
     * While the light draws the land too ({@link #cast}): what stands around the camera has to be there although nobody
     * looked at it yet. A few such sections a frame, only near enough and only those the sky can reach.
     */
    private static ObjectArrayList<RenderSection> behind(ObjectArrayList<RenderSection> now, SectionUpdateTracker t) {
        if (!ASKED_AGAIN.isEmpty()) {
            ASKED.clear();
            ASKED.addAll(ASKED_AGAIN);
            ASKED.addAll(now);
            ASKED_AGAIN.clear();
            return ASKED;
        }
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (!everything || reach <= 0 || level == null || now.size() > 8 || !(area instanceof net.minecraft.client.renderer.ViewArea grid)) return now;
        int n = grid.size(), found = 0, looked = 0;
        if (n == 0) return now;
        ASKED.clear();
        Object[] all = sectionsOf(grid);
        while (looked++ < 1024 && found < 4) {
            RenderSection s = (RenderSection) all[cursor = (cursor + 1) % n];
            if (s == null || s.getSectionMesh() != CompiledSectionMesh.UNCOMPILED) continue;
            var o = s.getRenderOrigin();
            if (Math.abs(o.getX() + 8 - castX) > reach + 8 || Math.abs(o.getZ() + 8 - castZ) > reach + 8) continue; // any part of it within reach
            int cx = o.getX() >> 4, cz = o.getZ() >> 4;
            if (!level.getChunkSource().hasChunk(cx, cz)) continue;
            int low = Integer.MAX_VALUE;
            for (int k = 0; k < 5; k++) low = Math.min(low, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, o.getX() + (k == 4 ? 8 : (k & 1) * 15), o.getZ() + (k == 4 ? 8 : (k >> 1) * 15)));
            if (o.getY() + 16 < low - 8) continue;
            SectionUpdateTracker.SectionDirtyState d = t.getDirtyState(s.getSectionNode());
            if (d == null || !d.isDirty()) continue;
            ASKED.add(s);
            found++;
        }
        if (found == 0) return now;
        ASKED.addAll(now);
        return ASKED;
    }

    private static Object[] gridSections;
    private static Object gridOf;

    private static Object[] sectionsOf(net.minecraft.client.renderer.ViewArea grid) {
        if (gridOf != grid) {
            gridOf = grid;
            gridSections = new Object[grid.size()];
            for (RenderSection s : grid.getSections()) if (s.index < gridSections.length) gridSections[s.index] = s;
        }
        return gridSections;
    }

    private static double reach, castX, castZ;

    private static int heap(GpuBuffer b) {
        for (int i = 0; i < HEAPS.size(); i++) if (HEAPS.get(i) == b) return i;
        for (int i = 0; i < HEAPS.size(); i++) {
            if (HEAPS.get(i).isClosed()) {
                HEAPS.set(i, b);
                return i;
            }
        }
        HEAPS.add(b);
        return HEAPS.size() - 1;
    }

    /** Writes down what a section draws now. Under the dispatcher's lock. False: it drew nothing before and draws nothing now. */
    private static boolean refresh(SectionRenderDispatcher d, RenderSection s) {
        SectionMesh mesh = s.getSectionMesh();
        int row = rowOf[s.index];
        int has = 0;
        boolean drew = row >= 0 || holds[s.index];
        if (mesh instanceof CompiledSectionMesh m && m.hasRenderableLayers()) {
            if (row < 0) {
                row = freeCount > 0 ? free[--freeCount] : rowCount++;
                if (rowCount * ROW > rows.length) {
                    rows = Arrays.copyOf(rows, rows.length * 2);
                    shownAt = Arrays.copyOf(shownAt, shownAt.length * 2);
                    isFresh = Arrays.copyOf(isFresh, isFresh.length * 2);
                    inList = Arrays.copyOf(inList, inList.length * 2);
                    listAt = Arrays.copyOf(listAt, listAt.length * 2);
                    unseen = Arrays.copyOf(unseen, unseen.length * 2);
                }
                unseen[row] = true;
                inList[row] = 0;
            }
            int at = row * ROW;
            boolean moving = false;
            for (ChunkSectionLayer layer : LAYERS) {
                SectionMesh.SectionDraw draw = m.getSectionDraw(layer);
                SectionRenderDispatcher.RenderSectionBufferSlice slice = d.getRenderSectionSlice(m, layer);
                if (slice == null || draw == null || draw.hasCustomIndexBuffer() && slice.indexBuffer() == null) continue;
                int faces = draw.indexCount() / 6, first = (int) (slice.vertexBufferOffset() / 16), baked = (int) ((slice.vertexBufferOffset() + (long) faces * layer.vertexBufferFaceSize()) / 16);
                has |= 1 << layer.ordinal();
                if (layer == ChunkSectionLayer.TRANSLUCENT) {
                    int w = at + WET0;
                    rows[w + W_HEAP] = heap(slice.vertexBuffer());
                    rows[w + W_FIRST] = first;
                    rows[w + W_BAKED] = baked;
                    rows[w + W_COUNT] = draw.indexCount();
                    rows[w + W_INDEX] = draw.hasCustomIndexBuffer() ? heap(slice.indexBuffer()) : -1;
                    rows[w + W_START] = draw.hasCustomIndexBuffer() ? (int) (slice.indexBufferOffset() / draw.indexType().bytes) : 0;
                    rows[w + W_TYPE] = draw.indexType().ordinal();
                    Undersides under = m.getTransparencyState() == null || !draw.hasCustomIndexBuffer() ? null : m.getTransparencyState().antimatter$undersides;
                    rows[w + W_ABOVE] = Float.floatToRawIntBits(under == null ? Float.MAX_VALUE : under.top);
                    rows[w + W_FEWER] = under == null ? 0 : under.count * 6;
                    FaceOrder box = m.antimatter$faces == null ? null : m.antimatter$faces[layer.ordinal()];
                    rows[w + W_LOW] = box == null ? ANY_LOW : box.low[0];
                    rows[w + W_HIGH] = box == null ? ANY_HIGH : box.high[0];
                    continue;
                }
                int o = at + (layer == ChunkSectionLayer.SOLID ? SIDE0 : CUT0);
                rows[o + HEAP] = heap(slice.vertexBuffer());
                rows[o + FIRST] = first;
                rows[o + BAKED] = baked;
                rows[o + FACES] = faces;
                FaceOrder order = m.antimatter$faces == null ? null : m.antimatter$faces[layer.ordinal()];
                moving |= order == null || order.moving;
                for (int i = 0; i < FaceOrder.SIDES; i++) {
                    rows[o + ENDS + i] = order != null ? order.end[i] : i < FaceOrder.FREE ? 0 : faces;
                    rows[o + NEARS + i] = Float.floatToRawIntBits(order != null ? order.near[i] : -Float.MAX_VALUE);
                    rows[o + LOWS + i] = order != null ? order.low[i] : ANY_LOW;
                    rows[o + HIGHS + i] = order != null ? order.high[i] : ANY_HIGH;
                }
            }
            var origin = s.getRenderOrigin();
            rows[at + X] = origin.getX();
            rows[at + Y] = origin.getY();
            rows[at + Z] = origin.getZ();
            rows[at + HAS] = moving && has != 0 ? has | MOVES : has;
            shownAt[row] = s.uploadedTime;
            if (has != 0 && !isFresh[row]) {
                isFresh[row] = true;
                if (freshCount == fresh.length) fresh = Arrays.copyOf(fresh, freshCount * 2);
                fresh[freshCount++] = row;
            }
        }
        if (has == 0 && row >= 0) {
            if (freeCount == free.length) free = Arrays.copyOf(free, freeCount * 2);
            free[freeCount++] = row;
            row = -1;
        }
        rowOf[s.index] = row;
        return (holds[s.index] = !mesh.getRenderableBlockEntities().isEmpty()) | drew | row >= 0;
    }

    private static void reset(int sections) {
        known = new RenderSection[sections];
        rowOf = new int[sections];
        holds = new boolean[sections];
        inPick = new int[sections];
        Arrays.fill(rowOf, -1);
        rowCount = freeCount = freshCount = 0;
        Arrays.fill(isFresh, false);
        HEAPS.clear();
        seenCount = liveCount = heapsUsed = 0; // a new world can begin with nothing in view, then nobody makes these lists anew
        picked = must = true;
        last = null;
        everything = false;
    }

    /** The draw lists of this frame, or null: the game makes them itself. Render thread, before any pass. */
    public static ChunkSectionsToRender prepare(LevelRenderer lr, Matrix4fc view, Vec3 camera, boolean ordered, long fade, int atlasWidth, int atlasHeight, int holes, boolean indirect) {
        SectionRenderDispatcher d = lr.sectionRenderDispatcher();
        var grid = lr.viewArea();
        if (d == null || grid == null || !Feature.TERRAIN.on() || !indirect && !PlainDraws.ready()) return null;
        frames++;
        if (plain == indirect) {
            plain = !indirect;
            last = null;
            allPlaces = true;
        }
        long now = Util.getMillis();
        boolean seenView = View.take(view, 8 + OUT), changed;
        sync(lr, d);
        changed = must || grown && System.nanoTime() - made >= WAIT;
        int mode = (Feature.TERRAIN_FACE_SKIP.on() ? 1 : 0) | (Feature.TERRAIN_OCCLUSION.on() ? 2 : 0) | (Direct.ready() ? 4 : 0);
        changed |= mode != lastMode | lastOrder != ordered | Fog.moved();
        boolean moved = !near(camera), held = !changed && last != null && seenView && lastView && !moved && facing();
        if (held) {
            reused++;
            if (fading) fade(now, fade);
        } else {
            why[must ? 0 : changed ? 5 : last == null ? 1 : !seenView || !lastView ? 2 : moved ? 3 : 4]++;
            if (stale) compact();
            must = grown = false;
            made = System.nanoTime();
            build(camera, seenView, ordered, now, fade);
            lastMode = mode;
            lastX = camera.x;
            lastY = camera.y;
            lastZ = camera.z;
            lastOrder = ordered;
            lastView = seenView;
            remember(lastKey);
        }
        GpuBufferSlice transform = RenderSystem.getDynamicUniforms().writeTerrainTransform(view, atlasWidth, atlasHeight);
        if (lastLargest != 0) RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).requestIndexCount(lastLargest);
        later = null;
        if (plain) return last = PlainDraws.frame(transform, lastLargest, camera, seenView);
        whole = new ChunkSectionsToRender.DrawIndirect(transform, lastDraws, lastLargest, lastInfos);
        heldBack = null;
        return last = twoSteps && seenView && look(camera, holes, transform) ? new ChunkSectionsToRender.DrawIndirect(transform, firstDraws, lastLargest, lastInfos) : whole;
    }

    /** Land behind land: what this frame does about it (Occlusion). True: the first step's list is drawn, not the whole one. */
    private static boolean look(Vec3 camera, int holes, GpuBufferSlice transform) {
        if (commandCount == 0) return false; // no land yet
        long t = System.nanoTime();
        try {
            int plan = Occlusion.plan(View.both(), camera, holes, commandCount);
            if (plan != Occlusion.NONE) {
                if (!secondSent) sendSecond();
                OcclusionGate.list(0);
                Occlusion.begin(plan, commandBuffer, laterBuffer, infoBuffer, whoBuffer, opaqueCount, commandCount, rowCount);
                OcclusionGate.list(1);
                OcclusionGate.work(System.nanoTime() - t);
            }
            if (Occlusion.whole()) return false;
            later = new ChunkSectionsToRender.DrawIndirect(transform, laterDraws, lastLargest, lastInfos);
            return true;
        } catch (Throwable e) {
            Occlusion.fail(e);
            later = null;
            return false;
        }
    }

    /** The rest of the land, once the first step is in the picture; null when everything was in the first. */
    public static ChunkSectionsToRender rest(ChunkSectionsToRender drawn) {
        if (plain) return drawn == last ? PlainDraws.second() : null;
        if (direct) return drawn == last && resting == ASK ? asked() : null;
        ChunkSectionsToRender next = later;
        later = null;
        if (next == null || drawn != last) return null;
        try {
            return Occlusion.second() ? next : null;
        } catch (Throwable e) {
            Occlusion.fail(e);
            return whole; // this frame draws everything, later ones do without the test
        }
    }

    public static void landStarts(RenderPass pass) {
        OcclusionGate.land(pass, 2);
    }

    /** With the time the second step took on this thread. */
    public static void landEnds(RenderPass pass, long work) {
        OcclusionGate.land(pass, 3);
        OcclusionGate.work(work);
    }

    /** Takes in what changed ({@link #must}, {@link #grown}). */
    private static void sync(LevelRenderer lr, SectionRenderDispatcher d) {
        var grid = lr.viewArea();
        if (missed) {
            missed = false;
            area = null;
        }
        if (area != grid) {
            area = grid;
            reset(grid.size());
        }
        boolean other = picked;
        if (other || !TOUCHED.isEmpty()) update(lr, d);
        if (stale && (other || must || System.nanoTime() - made >= WAIT)) compact();
    }

    /** The sections in view that hold block entities, in the game's order; or the game's own list of all sections in view. */
    public static ObjectArrayList<RenderSection> withBlocks(LevelRenderer lr, ObjectArrayList<RenderSection> all) {
        SectionRenderDispatcher d = lr.sectionRenderDispatcher();
        if (d == null || lr.viewArea() == null || !Feature.TERRAIN.on() || !Feature.SECTION_LISTS.on()) return all;
        Lane.await(Lane.LISTS); // the picture before makes its lists from the same rows
        sync(lr, d);
        return WITH_BLOCKS;
    }

    /** Whether the eye is still where the list allows it to be. */
    private static boolean near(Vec3 c) {
        double x = c.x - lastX, y = c.y - lastY, z = c.z - lastZ;
        return x * x + y * y + z * z <= MOVE * MOVE;
    }

    /** Whether the edges of the picture are still where the list allows them to be. */
    private static boolean facing() {
        float[] k = lastKey;
        for (int i = 0; i < 4; i++) {
            float x = k[i] - View.PX[i], y = k[4 + i] - View.PY[i], z = k[8 + i] - View.PZ[i];
            if (!(x * x + y * y + z * z <= TURN * TURN) || !(Math.abs(k[12 + i] - View.PD[i]) <= SHIFT)) return false;
        }
        return true;
    }

    private static void remember(float[] k) {
        for (int i = 0; i < 4; i++) {
            k[i] = View.PX[i];
            k[4 + i] = View.PY[i];
            k[8 + i] = View.PZ[i];
            k[12 + i] = View.PD[i];
        }
    }

    /**
     * Reads the sections that changed since the last frame, and the game's pick when it made a new one. The dispatcher's lock is held only while sections are read: its threads hold it while they copy finished land, and what
     * they give back in the meantime is filled with other land by this thread alone, after the frame.
     */
    private static void update(LevelRenderer lr, SectionRenderDispatcher d) {
        d.lock();
        try {
            for (RenderSection s; (s = TOUCHED.poll()) != null; ) {
                waiting.decrementAndGet();
                // Of an older view grid (its builders may still finish), or never in view so far.
                if (s.index >= known.length || known[s.index] != s && !(everything && sectionsOf(lr.viewArea())[s.index] == s)) continue;
                known[s.index] = s;
                int row = rowOf[s.index];
                if (row >= 0 && inList[row] == list) must = true;
                if (refresh(d, s) && inPick[s.index] == pick) stale = grown = true;
                if (everything) changed(s);
            }
            if (picked) {
                picked = false;
                List<RenderSection> all = lr.visibleSections();
                int n = all.size();
                if (seen.length < n) seen = Arrays.copyOf(seen, n + n / 2);
                stale |= n != seenCount;
                pick++;
                for (int i = 0; i < n; i++) {
                    RenderSection s = all.get(i);
                    int at = s.index;
                    if (known[at] != s) {
                        known[at] = s;
                        refresh(d, s);
                        stale = true;
                    }
                    inPick[at] = pick;
                    if (seen[i] != at) {
                        seen[i] = at;
                        stale = true;
                    }
                }
                seenCount = n;
            }
        } finally {
            d.unlock();
        }
    }

    /** The sections in view that have a mesh, with their places next to each other in memory. */
    private static void compact() {
        stale = false;
        if (live.length < seenCount) {
            int n = seen.length;
            live = new int[n];
            sx = new int[n];
            sy = new int[n];
            sz = new int[n];
            dist = new float[n];
            one = new float[n];
        }
        int n = 0, water = -1;
        boolean[] had = new boolean[HEAPS.size() * 3];
        heapsUsed = 0;
        WITH_BLOCKS.clear();
        for (int i = 0; i < seenCount; i++) {
            if (holds[seen[i]]) WITH_BLOCKS.add(known[seen[i]]);
            int row = rowOf[seen[i]];
            if (row < 0) continue;
            live[n] = row;
            if (inList[row] != list) {
                if (unseen[row]) grown = true;
                else must = true;
            } else if ((rows[row * ROW + HAS] & 1 << TRANSLUCENT) != 0) { // the order of water is one of distance
                if (listAt[row] < water) must = true;
                water = listAt[row];
            }
            int at = row * ROW;
            sx[n] = rows[at + X];
            sy[n] = rows[at + Y];
            sz[n++] = rows[at + Z];
            // Which heap comes first follows from all sections in view, as in the game, not from what the picture shows of them.
            int has = rows[at + HAS];
            if ((has & 1 << SOLID) != 0) heapUsed(had, rows[at + SIDE0 + HEAP] * 3 + SOLID);
            if ((has & 1 << CUTOUT) != 0) heapUsed(had, rows[at + CUT0 + HEAP] * 3 + CUTOUT);
        }
        liveCount = n;
    }

    private static void heapUsed(boolean[] had, int h) {
        if (had[h]) return;
        had[h] = true;
        if (heapsUsed == heapOrder.length) heapOrder = Arrays.copyOf(heapOrder, heapsUsed * 2);
        heapOrder[heapsUsed++] = h;
    }

    /** How far inside the picture each section reaches (below zero: outside), as long as the list is held. Plain loops the JIT turns into vector code. */
    private static void inside(Vec3 camera, int n, float move, float turn) {
        int bx = (int) Math.floor(camera.x), by = (int) Math.floor(camera.y), bz = (int) Math.floor(camera.z);
        float fx = (float) (camera.x - bx) - 8, fy = (float) (camera.y - by) - 8, fz = (float) (camera.z - bz) - 8;
        Arrays.fill(dist, 0, n, Float.MAX_VALUE);
        for (int p = 0; p < 4; p++) {
            float a = View.PX[p], b = View.PY[p], c = View.PZ[p], e = View.PD[p] - a * fx - b * fy - c * fz;
            float[] out = one;
            int[] xs = sx, ys = sy, zs = sz;
            for (int i = 0; i < n; i++) out[i] = a * (xs[i] - bx) + b * (ys[i] - by) + c * (zs[i] - bz) + e;
            float[] sum = dist;
            for (int i = 0; i < n; i++) sum[i] = Math.min(sum[i], out[i]);
        }
        // Moving by m brings a section nearer to every edge by at most m, turning by t by at most t times its distance.
        float more = move + SHIFT + turn * (14 + move);
        float[] sum = dist;
        int[] xs = sx, ys = sy, zs = sz;
        for (int i = 0; i < n; i++) {
            float x = xs[i] - bx - fx, y = ys[i] - by - fy, z = zs[i] - bz - fz;
            sum[i] += more + turn * (float) Math.sqrt(x * x + y * y + z * z);
        }
        if (Fog.any()) lost(n, bx, by, bz, fx, fy, fz, move);
    }

    /** Sections that even at their nearest point are lost in fog count as outside of the picture. */
    private static void lost(int n, int bx, int by, int bz, float fx, float fy, float fz, float move) {
        float round = Fog.round * Fog.round, wide = Fog.wide * Fog.wide, half = 8 + OUT + move, lid = Fog.lid - by - half - 8;
        float[] sum = dist;
        int[] xs = sx, ys = sy, zs = sz;
        for (int i = 0; i < n; i++) {
            float x = Math.max(Math.abs(xs[i] - bx - fx) - half, 0), y = Math.max(Math.abs(ys[i] - by - fy) - half, 0), z = Math.max(Math.abs(zs[i] - bz - fz) - half, 0);
            float side = x * x + z * z, up = y * y;
            sum[i] = Math.min(sum[i], ys[i] - by > lid ? Float.MAX_VALUE : Math.min(round - (side + up), wide - Math.max(side, up)));
        }
    }

    /** The commands of one layer in one heap (or, for water, one unbroken stretch of the order). */
    static final class Group {
        int layer, heap, index, type, count;
        int[] c = new int[5 * 1024], who = new int[4 * 1024];

        void add(int indices, int firstIndex, int info) {
            add(indices, firstIndex, info, 0, 0, 0, 0);
        }

        /** One run of faces; for Occlusion: whose they are, which sides, and the box around them (in the upper byte of both corners: the sides of the solid layer below faces with holes). */
        void add(int indices, int firstIndex, int info, int slot, int sides, int low, int high) {
            if (count * 5 == c.length) {
                c = Arrays.copyOf(c, c.length * 2);
                who = Arrays.copyOf(who, who.length * 2);
            }
            int w = count * 4;
            who[w] = slot;
            who[w + 1] = sides;
            who[w + 2] = low;
            who[w + 3] = high;
            int at = count++ * 5;
            c[at] = indices;
            c[at + 1] = 1;
            c[at + 2] = firstIndex;
            c[at + 3] = 0;
            c[at + 4] = info;
        }
    }

    /** The groups of one list; their arrays are used again for the next. */
    private static final class Groups {
        final List<Group> used = new ArrayList<>(), pool = new ArrayList<>();

        Group group(int layer, int heap, int index, int type, boolean lastOnly) {
            for (int i = used.size() - 1; i >= 0; i--) {
                Group g = used.get(i);
                if (g.layer == layer && g.heap == heap && g.index == index && g.type == type) return g;
                if (lastOnly) break;
            }
            Group g = used.size() < pool.size() ? pool.get(used.size()) : null;
            if (g == null) pool.add(g = new Group());
            g.layer = layer;
            g.heap = heap;
            g.index = index;
            g.type = type;
            g.count = 0;
            used.add(g);
            return g;
        }
    }

    /** What the player sees (kept as long as the list on the GPU is), and what a light sees. */
    private static final Groups MAIN = new Groups(), CASTS = new Groups();
    private static final List<Group> GROUPS = MAIN.used;

    private static void place(int index, int at, int first, int baked, float visibility) {
        long p = places + (long) index * PLACE;
        MemoryUtil.memPutInt(p, rows[at + X]);
        MemoryUtil.memPutInt(p + 4, rows[at + Y]);
        MemoryUtil.memPutInt(p + 8, rows[at + Z]);
        MemoryUtil.memPutFloat(p + 12, visibility);
        MemoryUtil.memPutInt(p + 16, first);
        MemoryUtil.memPutInt(p + 20, baked);
    }

    private static void place(int row) {
        int at = row * ROW, has = rows[at + HAS], to = fadeRoom + row * 3;
        if ((has & 1 << SOLID) != 0) place(to + SOLID, at, rows[at + SIDE0 + FIRST], rows[at + SIDE0 + BAKED], 1);
        if ((has & 1 << CUTOUT) != 0) place(to + CUTOUT, at, rows[at + CUT0 + FIRST], rows[at + CUT0 + BAKED], 1);
        if ((has & 1 << TRANSLUCENT) != 0) place(to + TRANSLUCENT, at, rows[at + WET0 + W_FIRST], rows[at + WET0 + W_BAKED], 1);
    }

    /** Where the place of a layer stands; one that fades in gets one of its own at the front. */
    private static int info(int row, int layer, int first, int baked, float visibility) {
        placesUsed++;
        if (visibility >= 1) return fadeRoom + row * 3 + layer;
        place(fadeCount, row * ROW, first, baked, visibility);
        fadeRow[fadeCount] = row;
        return fadeCount++;
    }

    /** Brings the places of changed rows up to date, with room for so many that fade in. */
    private static void placesFor(int fades) {
        if (places == 0 || fades > fadeRoom || shownAt.length > placeRows) {
            while (fades > fadeRoom) fadeRoom *= 2;
            placeRows = shownAt.length;
            fadeRow = new int[fadeRoom];
            places = MemoryUtil.nmemReallocChecked(places, (fadeRoom + placeRows * 3L) * PLACE);
            for (int i = 0; i < rowCount; i++) place(i); // a free row's old numbers do no harm: nothing draws it
            allPlaces = true;
        } else {
            for (int i = 0; i < freshCount; i++) place(fresh[i]);
        }
    }

    /** Only the sections that fade in have changed: their visibility is sent anew, the rest of the list stays. */
    private static void fade(long now, long fade) {
        faded++;
        fading = false;
        for (int i = 0; i < fadeCount; i++) {
            float v = visibility(fadeRow[i], now, fade);
            if (v < 1) fading = true;
            MemoryUtil.memPutFloat(places + (long) i * PLACE + 12, v);
            if (direct) MemoryUtil.memPutFloat(looks + (long) i * LOOK + 12, v);
        }
        if (plain) PlainDraws.list(LAYERS, HEAPS, GROUPS, commandCount, opaqueCount, places);
        else if (direct) sendLooks(fadeCount);
        else sendPlaces(0, fadeCount);
    }

    private static void sendPlaces(int from, int to) {
        if (to > from) RenderSystem.getDevice().createCommandEncoder().writeToBuffer(infoBuffer.slice((long) from * PLACE, (long) (to - from) * PLACE), MemoryUtil.memByteBuffer(places + (long) from * PLACE, (to - from) * PLACE));
    }

    /** RenderSection.getVisibility. */
    private static float visibility(int row, long now, long fade) {
        long age = now - shownAt[row];
        return age >= fade ? 1 : (float) age / (float) fade;
    }

    private static int least(int a, int b) {
        return Math.min(a & 255, b & 255) | Math.min(a & 0xff00, b & 0xff00) | Math.min(a & 0xff0000, b & 0xff0000);
    }

    private static int most(int a, int b) {
        return Math.max(a & 255, b & 255) | Math.max(a & 0xff00, b & 0xff00) | Math.max(a & 0xff0000, b & 0xff0000);
    }

    private static void build(Vec3 camera, boolean exact, boolean ordered, long now, long fade) {
        int n = liveCount;
        GROUPS.clear();
        fadeCount = 0;
        lastLargest = 0;
        tooLarge = false;
        placesUsed = 0;
        if (exact) inside(camera, n, MOVE, TURN);
        int fades = 0;
        for (int i = 0; i < n; i++) if (now - shownAt[live[i]] < fade) fades += 3;
        placesFor(fades);
        sectionsIn += n;
        boolean sides = Feature.TERRAIN_FACE_SKIP.on();
        Group[] byHeap = new Group[HEAPS.size() * 3];
        for (int i = 0; i < heapsUsed; i++) byHeap[heapOrder[i]] = MAIN.group(heapOrder[i] % 3, heapOrder[i] / 3, -1, -1, false);
        int left = 0;
        for (int i = 0; i < n; i++) {
            if (exact && !(dist[i] >= 0)) continue;
            left++;
            int row = live[i], at = row * ROW, has = rows[at + HAS];
            float visibility = visibility(row, now, fade);
            int solid = 0; // the sides of its solid layer that are in the list
            for (int k = SKIP; k < 2; k++) {
                if ((has & 1 << (k == 0 ? SOLID : CUTOUT)) == 0) continue;
                int o = at + (k == 0 ? SIDE0 : CUT0), heap = rows[o + HEAP], faces = rows[o + FACES];
                facesAll += faces;
                tooLarge |= faces >= Direct.FACES;
                int layer = k == 0 ? SOLID : CUTOUT;
                Group g = byHeap[heap * 3 + layer];
                int info = -1, from = -1, to = 0, begin = 0, drawn = 0, low = 0, high = 0, slot = row * 2 + k, below = k == 0 ? 0 : solid;
                float cx = (float) (camera.x - rows[at + X]), cy = (float) (camera.y - rows[at + Y]), cz = (float) (camera.z - rows[at + Z]);
                for (int s = 0; s < FaceOrder.SIDES; s++) {
                    int end = rows[o + ENDS + s];
                    if (end == begin) continue;
                    if (!sides || s == FaceOrder.FREE
                            || FaceOrder.NX[s] * cx + FaceOrder.NY[s] * cy + FaceOrder.NZ[s] * cz + (SWAY + MOVE) * (s > 6 ? 2 : 1) > Float.intBitsToFloat(rows[o + NEARS + s])) {
                        int lo = rows[o + LOWS + s], hi = rows[o + HIGHS + s];
                        if (from >= 0 && begin - to > GAP) {
                            if (info < 0) info = info(row, layer, rows[o + FIRST], rows[o + BAKED], visibility);
                            g.add((to - from) * 6, from * 6, info, slot, drawn, low | below << 24, high | below >> 8 << 24);
                            solid |= drawn;
                            facesDrawn += to - from;
                            from = -1;
                        }
                        if (from < 0) {
                            from = begin;
                            drawn = 1 << s;
                            low = lo;
                            high = hi;
                        } else {
                            drawn |= 1 << s;
                            low = least(low, lo);
                            high = most(high, hi);
                        }
                        to = end;
                    }
                    begin = end;
                }
                if (from < 0) continue;
                if (info < 0) info = info(row, layer, rows[o + FIRST], rows[o + BAKED], visibility);
                g.add((to - from) * 6, from * 6, info, slot, drawn, low | below << 24, high | below >> 8 << 24);
                solid |= drawn;
                facesDrawn += to - from;
                if (to * 6 > lastLargest) lastLargest = to * 6;
            }
        }
        sectionsLeft += left;
        for (int j = 0; j < n; j++) {
            int i = ordered ? n - 1 - j : j; // from far to near, as the game does
            if (exact && !(dist[i] >= 0)) continue;
            int row = live[i], at = row * ROW;
            if ((rows[at + HAS] & 1 << TRANSLUCENT) == 0) continue;
            int w = at + WET0, index = rows[w + W_INDEX];
            Group g = MAIN.group(TRANSLUCENT, rows[w + W_HEAP], index, index < 0 ? -1 : rows[w + W_TYPE], ordered);
            int indices = rows[w + W_COUNT], start = rows[w + W_START];
            facesAll += indices / 6;
            tooLarge |= indices / 6 >= Direct.FACES;
            if (sides && camera.y - rows[at + Y] - SWAY - MOVE > Float.intBitsToFloat(rows[w + W_ABOVE])) {
                start += indices; // the list without undersides comes right after the complete one
                indices -= rows[w + W_FEWER];
            }
            facesDrawn += indices / 6;
            g.add(indices, start, info(row, TRANSLUCENT, rows[w + W_FIRST], rows[w + W_BAKED], visibility(row, now, fade)), row, 0, rows[w + W_LOW], rows[w + W_HIGH]);
            if (index < 0 && rows[w + W_COUNT] > lastLargest) lastLargest = rows[w + W_COUNT];
        }
        fading = fadeCount > 0;
        list++;
        for (int i = 0; i < n; i++) {
            int row = live[i];
            inList[row] = list;
            listAt[row] = i;
            unseen[row] = false;
        }
        upload();
    }

    private static GpuBuffer room(GpuBuffer b, String name, int usage, long need, long size) {
        if (b != null && b.size() >= need && (b.usage() & usage) == usage) return b;
        if (b != null) b.close();
        return RenderSystem.getDevice().createBuffer(() -> name, usage | GpuBuffer.USAGE_COPY_DST, size);
    }

    private static void upload() {
        commandCount = opaqueCount = 0;
        for (Group g : GROUPS) {
            commandCount += g.count;
            if (g.layer != TRANSLUCENT) opaqueCount += g.count; // these come first
        }
        if (plain) {
            twoSteps = direct = false;
            PlainDraws.list(LAYERS, HEAPS, GROUPS, commandCount, opaqueCount, places);
            runs += commandCount;
            settled();
            return;
        }
        if (commandCount > commandRoom) {
            commandRoom = Math.max(8192, commandCount * 2);
            commands = MemoryUtil.nmemReallocChecked(commands, commandRoom * 20L);
            whos = MemoryUtil.nmemReallocChecked(whos, commandRoom * 16L);
        }
        lastDraws = new EnumMap<>(ChunkSectionLayer.class);
        for (ChunkSectionLayer l : LAYERS) {
            lastDraws.put(l, new ArrayList<>());
        }
        direct = Direct.ready() && !tooLarge;
        twoSteps = !direct && Occlusion.worth(opaqueCount) && Occlusion.on();
        secondSent = false;
        resting = WHOLE;
        Occlusion.fresh();
        if (commandCount == 0) {
            lastInfos = new GpuBufferSlice(null, 0, 0);
            return;
        }
        if (direct) {
            write();
            return;
        }
        int storage = twoSteps ? Occlusion.STORAGE : 0;
        commandBuffer = room(commandBuffer, "Antimatter section commands", GpuBuffer.USAGE_INDIRECT_PARAMETERS | storage, commandCount * 20L, commandRoom * 20L);
        GpuBuffer before = infoBuffer;
        long placeBytes = (fadeRoom + placeRows * 3L) * PLACE;
        infoBuffer = room(infoBuffer, "Antimatter section places", GpuBuffer.USAGE_VERTEX | storage, placeBytes, placeBytes);
        var out = MemoryUtil.memIntBuffer(commands, commandRoom * 5);
        long at = 0;
        for (Group g : GROUPS) {
            out.put(g.c, 0, g.count * 5);
            long size = g.count * 20L;
            if (g.count > 0) lastDraws.get(LAYERS[g.layer]).add(draws(g, commandBuffer.slice(at, size)));
            at += size;
        }
        runs += commandCount;
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(commandBuffer.slice(0, commandCount * 20L), MemoryUtil.memByteBuffer(commands, commandCount * 20));
        lastInfos = infoBuffer.slice(0, placeBytes);
        sendPlaces(0, fadeCount);
        if (allPlaces || infoBuffer != before) {
            sendPlaces(fadeRoom, fadeRoom + rowCount * 3);
        } else {
            Arrays.sort(fresh, 0, freshCount);
            for (int i = 0; i < freshCount; ) { // rows close to each other go in one piece
                int from = fresh[i], to = from;
                while (++i < freshCount && fresh[i] - to <= 32) to = fresh[i];
                sendPlaces(fadeRoom + from * 3, fadeRoom + to * 3 + 3);
            }
        }
        allPlaces = false;
        settled();
    }

    /**
     * What only Occlusion needs, once for a list and not before it is asked for: the boxes, and room for the commands of the
     * two steps. Water keeps its order: its commands stay in their places and are switched on and off.
     */
    private static void sendSecond() {
        int opaqueGroups = 0, water = commandCount - opaqueCount;
        for (Group g : GROUPS) if (g.layer != TRANSLUCENT) opaqueGroups++;
        if (opaqueGroups > Occlusion.GROUPS) throw new IllegalStateException(opaqueGroups + " groups of draws");
        laterBuffer = room(laterBuffer, "Antimatter section commands, two steps", GpuBuffer.USAGE_INDIRECT_PARAMETERS | GpuBuffer.USAGE_COPY_SRC | Occlusion.STORAGE, (opaqueCount + commandCount) * 20L, commandRoom * 40L);
        whoBuffer = room(whoBuffer, "Antimatter section boxes", Occlusion.STORAGE, commandCount * 16L, commandRoom * 16L);
        firstDraws = new EnumMap<>(ChunkSectionLayer.class);
        laterDraws = new EnumMap<>(ChunkSectionLayer.class);
        for (ChunkSectionLayer l : LAYERS) {
            firstDraws.put(l, new ArrayList<>());
            laterDraws.put(l, new ArrayList<>());
        }
        int[] starts = new int[opaqueGroups];
        int at = 0, n = 0;
        long to = whos;
        for (Group g : GROUPS) {
            boolean solid = g.layer != TRANSLUCENT;
            int number = solid ? n << 16 : 0;
            for (int i = 0, end = g.count * 4; i < end; i += 4, to += 16) {
                MemoryUtil.memPutInt(to, g.who[i]);
                MemoryUtil.memPutInt(to + 4, g.who[i + 1] | number | (moves(g, i / 4) ? Occlusion.MOVES : 0));
                MemoryUtil.memPutInt(to + 8, g.who[i + 2]);
                MemoryUtil.memPutInt(to + 12, g.who[i + 3]);
            }
            if (solid) starts[n++] = g.count > 0 ? at : -1;
            if (g.count > 0) {
                ChunkSectionLayer l = LAYERS[g.layer];
                firstDraws.get(l).add(draws(g, laterBuffer.slice((solid ? at : opaqueCount + at) * 20L, g.count * 20L)));
                if (solid) laterDraws.get(l).add(draws(g, laterBuffer.slice((opaqueCount + at) * 20L, g.count * 20L)));
            }
            at += g.count;
        }
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.writeToBuffer(whoBuffer.slice(0, commandCount * 16L), MemoryUtil.memByteBuffer(whos, commandCount * 16));
        if (water > 0) encoder.writeToBuffer(laterBuffer.slice(opaqueCount * 40L, water * 20L), MemoryUtil.memByteBuffer(commands + opaqueCount * 20L, water * 20));
        Occlusion.list(starts, n, opaqueCount);
        secondSent = true;
    }

    /** The lists for Direct: nothing of the draws goes to the graphics card's memory, only the places of the sections in the list do. */
    private static void write() {
        if (commandCount > directRoom) {
            directRoom = Math.max(8192, commandCount * 2);
            directs = MemoryUtil.nmemReallocChecked(directs, directRoom * 12L);
        }
        if (placesUsed > lookRoom) {
            lookRoom = Math.max(4096, placesUsed * 2);
            looks = MemoryUtil.nmemReallocChecked(looks, (long) lookRoom * LOOK);
        }
        if (number.length < fadeRoom + placeRows * 3) {
            number = new int[fadeRoom + placeRows * 3];
            numberOf = new int[number.length];
        }
        numbering++;
        // The buffers of the game's kind of list have to be there, their content is not read.
        commandBuffer = room(commandBuffer, "Antimatter section commands", GpuBuffer.USAGE_INDIRECT_PARAMETERS, commandCount * 20L, commandRoom * 20L);
        infoBuffer = room(infoBuffer, "Antimatter section places", GpuBuffer.USAGE_VERTEX, PLACE, (long) placeRows * PLACE);
        lookBuffer = room(lookBuffer, "Antimatter section places to look up", GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_UNIFORM, (long) placesUsed * LOOK, (long) lookRoom * LOOK);
        int at = 0, used = 0;
        for (; used < fadeCount; used++) look(used, used); // those that fade in come first here too
        manyWindows = placesUsed > Direct.WINDOW;
        if (manyWindows && windows.length < directRoom) windows = new int[directRoom];
        for (Group g : GROUPS) {
            if (g.count > 0) lastDraws.get(LAYERS[g.layer]).add(draws(g, commandBuffer.slice(at * 20L, g.count * 20L)));
            int[] c = g.c;
            long p = directs + at * 12L;
            for (int i = 0, n = g.count * 5; i < n; i += 5, p += 12) {
                int place = c[i + 4];
                if (numberOf[place] != numbering) look(place, used++);
                MemoryUtil.memPutInt(p, c[i + 2]);
                MemoryUtil.memPutInt(p + 4, c[i]);
                int as = number[place];
                if (manyWindows) {
                    windows[at + i / 5] = as / Direct.WINDOW;
                    as %= Direct.WINDOW;
                }
                MemoryUtil.memPutInt(p + 8, as + 1 << Direct.BITS);
            }
            at += g.count;
        }
        runs += commandCount;
        lastInfos = infoBuffer.slice(0, PLACE);
        sendLooks(used);
        settled();
        allPlaces = true;
    }

    private static void look(int place, int as) {
        numberOf[place] = numbering;
        number[place] = as;
        long to = looks + (long) as * LOOK;
        MemoryUtil.memCopy(places + (long) place * PLACE, to, PLACE);
        MemoryUtil.memPutLong(to + PLACE, 0);
    }

    private static void sendLooks(int count) {
        if (count > 0) RenderSystem.getDevice().createCommandEncoder().writeToBuffer(lookBuffer.slice(0, (long) count * LOOK), MemoryUtil.memByteBuffer(looks, count * LOOK));
    }

    /** The places of all rows written so far have been dealt with. */
    private static void settled() {
        for (int i = 0; i < freshCount; i++) isFresh[fresh[i]] = false;
        freshCount = 0;
    }

    // ---- a view at rest, with lists the CPU writes
    /**
     * What Direct draws cannot be decided within the frame: the list is written by the CPU before anything is drawn. But a
     * view that rests can be asked about: one frame draws everything as always, and between the land whose holes stand
     * still and the rest of it (kelp, fire) the graphics card notes which runs lie behind that land (Occlusion.ask). When
     * the answer is there, the list is written again without them, for as long as neither the view nor the land changes.
     */
    private static final int WHOLE = 0, ASK = 1, ANSWER = 2;
    private static int resting;
    private static ChunkSectionsToRender.DrawIndirect heldBack;

    /** Within the picture: the question, and then the runs that waited for it. */
    private static ChunkSectionsToRender asked() {
        try {
            Occlusion.ask();
        } catch (Throwable e) {
            Occlusion.fail(e);
        }
        resting = ANSWER;
        return heldBack;
    }

    /** Whether a run of a layer with holes belongs to a section where some of them move. */
    private static boolean moves(Group g, int i) {
        return g.layer == CUTOUT && (rows[(g.who[i * 4] >> 1) * ROW + HAS] & MOVES) != 0;
    }

    /** Whether these draws are a list the CPU wrote (Direct), which needs pipelines of its own. */
    public static boolean direct(ChunkSectionsToRender draws) {
        return direct && (draws == last || draws == heldBack && heldBack != null);
    }

    /** One group of draws of this frame, by the CPU's own list. */
    public static void draw(RenderPass pass, GpuBufferSlice list, int count) {
        int first = (int) (list.offset() / 20);
        if (!manyWindows) {
            Direct.draw(pass, lookBuffer, directs + first * 12L, count, 0);
            return;
        }
        for (int from = first, end = first + count, to; from < end; from = to) {
            for (to = from + 1; to < end && windows[to] == windows[from]; ) to++;
            Direct.draw(pass, lookBuffer, directs + from * 12L, to - from, windows[from]);
        }
    }

    private static ChunkSectionsToRender.GpuMultiDrawIndexedIndirect draws(Group g, GpuBufferSlice where) {
        return draws(g, where, g.count);
    }

    private static ChunkSectionsToRender.GpuMultiDrawIndexedIndirect draws(Group g, GpuBufferSlice where, int count) {
        return new ChunkSectionsToRender.GpuMultiDrawIndexedIndirect(HEAPS.get(g.heap).slice(), g.index < 0 ? null : HEAPS.get(g.index).slice(),
                g.index < 0 ? null : IndexType.values()[g.type], where, count);
    }

    // ---- land for another eye than the player's (the light of a shadow map): all sections with a mesh, not only those in view

    /** Every section of the view grid is kept, also those never in view so far. */
    private static volatile boolean everything;
    private static int version;
    private static final int[] changedAt = new int[1024 * 3];

    private static void changed(RenderSection s) {
        var o = s.getRenderOrigin();
        int i = (version++ & 1023) * 3;
        changedAt[i] = o.getX();
        changedAt[i + 1] = o.getY();
        changedAt[i + 2] = o.getZ();
    }

    /** Goes up with every section that changes its mesh (only while somebody uses {@link #cast}). */
    public static int version() {
        return version;
    }

    /** How near (blocks, sideways) a section changed since a version; infinite when none did, 0 when too many did to say. */
    public static double changedSince(int since, double x, double z) {
        int n = version - since;
        if (n <= 0) return Double.POSITIVE_INFINITY;
        if (n > 1024) return 0;
        double best = Double.POSITIVE_INFINITY;
        for (int v = since; v < version; v++) {
            int i = (v & 1023) * 3;
            double dx = Math.max(0, Math.abs(x - changedAt[i] - 8) - 8), dz = Math.max(0, Math.abs(z - changedAt[i + 2] - 8) - 8);
            best = Math.min(best, Math.max(dx, dz));
        }
        return best;
    }

    /** One run of draws with the same buffers: {@code count} commands from {@code from} on. {@code index} null: the shared quad indices. */
    public record Piece(ChunkSectionLayer layer, GpuBuffer vertices, GpuBuffer index, IndexType type, int from, int count) {
    }

    /** What {@link #cast} found: draw commands (five ints each) and places (24 bytes each, as the land's instance data). */
    public static final class Cast {
        public final List<Piece> pieces = new ArrayList<>();
        public int[] commands = new int[5 * 4096], places = new int[6 * 4096];
        public int commandCount, placeCount, sections, faces;
        /** Indices the shared quad buffer must have. */
        public int largest;

        private int place(int at, int first, int baked) {
            if ((placeCount + 1) * 6 > places.length) places = Arrays.copyOf(places, places.length * 2);
            int o = placeCount * 6;
            places[o] = rows[at + X];
            places[o + 1] = rows[at + Y];
            places[o + 2] = rows[at + Z];
            places[o + 3] = Float.floatToRawIntBits(1);
            places[o + 4] = first;
            places[o + 5] = baked;
            return placeCount++;
        }
    }

    /**
     * All land inside {@code planes} (four floats each, pointing in, relative to {@code x y z}). {@code lx ly lz}: where
     * the light comes from; sides of solid blocks that look away from it are left out, because what they would cover the
     * block's lit sides cover as well. {@code build}: up to there also sections nobody has looked at yet are made.
     * False: there is no land now.
     */
    public static boolean cast(LevelRenderer lr, Cast out, float[] planes, int planeCount, double x, double y, double z, float lx, float ly, float lz, double limit, boolean water, double build) {
        reach = build;
        castX = x;
        castZ = z;
        out.pieces.clear();
        out.commandCount = out.placeCount = out.sections = out.faces = out.largest = 0;
        SectionRenderDispatcher d = lr.sectionRenderDispatcher();
        var grid = lr.viewArea();
        if (d == null || grid == null) return false; // also with the game's own lists in the picture (terrain.regions off): the light always takes this one
        d.lock();
        try {
            if (!everything || area != grid) {
                sync(lr, d); // a new grid forgets everything first
                everything = true;
                for (RenderSection s : grid.getSections()) {
                    if (s.index >= known.length || known[s.index] == s) continue;
                    known[s.index] = s;
                    refresh(d, s);
                }
                version += 2048; // whoever drew before knows nothing any more
            } else {
                sync(lr, d);
            }
            CASTS.used.clear();
            int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
            float fx = (float) (x - bx), fy = (float) (y - by), fz = (float) (z - bz), half = 8 + OUT;
            Group[] byHeap = new Group[HEAPS.size() * 2];
            boolean sides = Feature.TERRAIN_FACE_SKIP.on();
            int skipped = 0;
            for (int s = 0; s < FaceOrder.SIDES; s++) if (sides && s != FaceOrder.FREE && FaceOrder.NX[s] * lx + FaceOrder.NY[s] * ly + FaceOrder.NZ[s] * lz < -0.02F) skipped |= 1 << s;
            for (int i = 0; i < known.length; i++) {
                int row = rowOf[i];
                if (row < 0) continue;
                int at = row * ROW, has = rows[at + HAS];
                float cx = rows[at + X] - bx + 8 - fx, cy = rows[at + Y] - by + 8 - fy, cz = rows[at + Z] - bz + 8 - fz;
                if (limit > 0 && (Math.abs(cx) - 8 > limit || Math.abs(cz) - 8 > limit)) continue;
                boolean in = true;
                for (int p = 0; in && p < planeCount * 4; p += 4) {
                    float a = planes[p], b = planes[p + 1], c = planes[p + 2];
                    in = a * cx + b * cy + c * cz + planes[p + 3] + half * (Math.abs(a) + Math.abs(b) + Math.abs(c)) >= 0;
                }
                if (!in) continue;
                out.sections++;
                for (int k = 0; k < 2; k++) {
                    if ((has & 1 << (k == 0 ? SOLID : CUTOUT)) == 0) continue;
                    int o = at + (k == 0 ? SIDE0 : CUT0), heap = rows[o + HEAP], from = -1, to = 0, begin = 0, place = -1;
                    Group g = byHeap[heap * 2 + k];
                    if (g == null) g = byHeap[heap * 2 + k] = CASTS.group(k == 0 ? SOLID : CUTOUT, heap, -1, -1, false);
                    for (int s = 0; s <= FaceOrder.SIDES; s++) {
                        int end = s < FaceOrder.SIDES ? rows[o + ENDS + s] : begin;
                        boolean last = s == FaceOrder.SIDES;
                        if (!last && end == begin) continue;
                        if (!last && (k == 1 || (skipped & 1 << s) == 0)) {
                            if (from < 0) from = begin;
                            to = end;
                        } else if (from >= 0 && (last || end - begin > GAP)) {
                            if (place < 0) place = out.place(at, rows[o + FIRST], rows[o + BAKED]);
                            g.add((to - from) * 6, from * 6, place);
                            out.faces += to - from;
                            if (to * 6 > out.largest) out.largest = to * 6;
                            from = -1;
                        }
                        begin = end;
                    }
                }
                if (water && (has & 1 << TRANSLUCENT) != 0) {
                    int w = at + WET0, index = rows[w + W_INDEX];
                    CASTS.group(TRANSLUCENT, rows[w + W_HEAP], index, index < 0 ? -1 : rows[w + W_TYPE], false).add(rows[w + W_COUNT], rows[w + W_START], out.place(at, rows[w + W_FIRST], rows[w + W_BAKED]));
                    out.faces += rows[w + W_COUNT] / 6;
                    if (index < 0 && rows[w + W_COUNT] > out.largest) out.largest = rows[w + W_COUNT];
                }
            }
            for (Group g : CASTS.used) {
                if (g.count == 0) continue;
                if ((out.commandCount + g.count) * 5 > out.commands.length) out.commands = Arrays.copyOf(out.commands, Math.max(out.commands.length * 2, (out.commandCount + g.count) * 5));
                System.arraycopy(g.c, 0, out.commands, out.commandCount * 5, g.count * 5);
                out.pieces.add(new Piece(LAYERS[g.layer], HEAPS.get(g.heap), g.index < 0 ? null : HEAPS.get(g.index), g.index < 0 ? null : IndexType.values()[g.type], out.commandCount, g.count));
                out.commandCount += g.count;
            }
            CASTS.used.clear();
        } finally {
            d.unlock();
        }
        if (out.largest != 0) RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).requestIndexCount(out.largest);
        return true;
    }

    /** Nobody casts any more: only sections in view are kept up to date again. */
    public static void castEnd() {
        everything = false;
    }

    private static long f3Lists, f3In, f3Left;
    private static String f3 = "0 drawn";

    /** For F3: how many of the sections in the picture are drawn, on average since it was asked last. A view at rest keeps its list. */
    public static String f3() {
        long lists = frames - reused, n = lists - f3Lists;
        if (n > 0) {
            f3 = ee.vance.antimatter.client.F3Facts.part((sectionsLeft - f3Left) / n, (sectionsIn - f3In) / n, "drawn");
            f3Lists = lists;
            f3In = sectionsIn;
            f3Left = sectionsLeft;
        }
        return f3;
    }

    public static String stats() {
        long built = Math.max(1, frames - reused);
        return String.format(Locale.ROOT, "Terrain lists: %d frames, %d drawn from the list before (%d with new visibility); per new list %.0f of %.0f sections in the picture, %.0f of %.0f faces, %.0f runs; %d sections known, %d heaps; made anew for: change %d, new land %d, first %d, no view %d, moved %d, turned %d; looked for changed sections %d times, not %d times",
                frames, reused, faded, (double) sectionsLeft / built, (double) sectionsIn / built, (double) facesDrawn / built, (double) facesAll / built, (double) runs / built, rowCount - freeCount, HEAPS.size(), why[0], why[5], why[1], why[2], why[3], why[4], walks, spared);
    }
}
