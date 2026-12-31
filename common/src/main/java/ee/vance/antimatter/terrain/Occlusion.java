package ee.vance.antimatter.terrain;

import com.mojang.blaze3d.shaders.ProgramManager;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.BlockPos;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * Two-phase occlusion against this frame's own depth (GL 4.3). Nothing visible can be culled:
 * <ol>
 *   <li>Phase 1: the solid layer of the sections that were visible a few frames ago (a hint read back without
 *       waiting; any section without a fresh hint is tested).</li>
 *   <li>Test: every section's exact geometry box (grown by a margin that outruns float and depth rounding) is
 *       rasterized against that depth with early depth testing; a fragment that survives marks the section visible
 *       and switches on its draw commands in every layer (instance count 0 to 1, written by the GPU).</li>
 *   <li>Phase 2 and the later layers draw with glMultiDrawElementsIndirect: hidden sections cost nothing.</li>
 * </ol>
 * Why exact: if any fragment of a section is visible in vanilla's image, it is in front of (or level with) everything
 * phase 1 drew at that pixel; the box surface lies in front of the fragment by the margin, so the box passes the depth
 * test there too. Sections whose box the near plane could clip (the eye inside or close) are always drawn.
 *
 * <p>Same idea as Horizon's two-phase raster occlusion (gfx/cull.rs, MIT): last frame's visible set, boxes against
 * that depth, the fragment shader writes the instance count.
 */
final class Occlusion {
    private static final int CMD = 20; // DrawElementsIndirectCommand: count, instanceCount, firstIndex, baseVertex, baseInstance
    private static final int RING = 6;
    /**
     * Frames a mapped readback waits before it is read without asking a fence: a fence query, like a glGet, makes a
     * threaded driver catch up (with an RTX 4060 the fence checks were the last 0.06 ms of the store's render thread
     * standing). If the GPU had not written the result yet, the hints are from an older test: hints only decide which
     * sections draw without a test, so nothing drawn changes, only how much is drawn.
     */
    private static final int READ_AGE = 4;
    private static final long[] readFrame = new long[RING];
    private static final boolean[] readPending = new boolean[RING];

    private static Boolean supported;
    private static int program;
    private static int viewBuf;
    private static final int VIEW_BINDING = 0;
    private static int vao;
    private static int cmdBuf;
    private static int boxBuf;
    private static int rangeBuf;
    private static int visBuf;
    private static final int[] readBuf = new int[RING];
    private static final long[] fence = new long[RING];
    private static final SectionData[][] readSecs = new SectionData[RING][];
    private static final int[] readCount = new int[RING];
    /** GL 4.4: each readback buffer mapped for good (no driver call to read a result), its capacity in bytes. */
    private static final long[] readMap = new long[RING];
    private static final long[] readCap = new long[RING];
    private static int ring;

    // frame build
    static long builtFrame = -1;
    private static long cmds; // native command array
    private static int cmdCap;
    private static int cmdCount;
    /** Command array position of each list: 0 solid phase 1, 1 solid phase 2, 2..5 layers 1..4. */
    /** Command lists: 0 = solid phase 1, l + 1 = layer l (for the solid layer: its phase 2). */
    private static int[] listBase = new int[6];
    private static Terrain.Batches[] batches = new Terrain.Batches[6];
    /** Longest run of commands one tested section switches on in one list: the shader's loop never goes further. */
    private static int maxRun;
    /** Bytes of test ranges per tested section: one (first, count) pair per layer. */
    private static int rangeStride = 40;
    /** Layer count the box test program was built for. */
    private static int programLayers;
    private static SectionData[] secs = new SectionData[1024];
    /** The render section of each gathered section, and the layers it draws this frame (bit per layer). */
    private static RenderSection[] secObj = new RenderSection[1024];
    private static int[] layerMask = new int[1024];
    private static boolean[] phase1 = new boolean[1024];
    private static int[] testIndex = new int[1024];
    private static int secCount;
    private static int tested;
    /** Only these first boxes have commands to enable. The remaining boxes just refresh phase 1 hints. */
    private static int candidates;
    private static boolean feedbackDirty;
    private static final Feedback FEEDBACK = new Feedback();
    private static final long[] skippedRead = new long[READ_AGE];
    private static long lastHidden;
    private static long readsSkipped;
    private static long refreshBoxesSkipped;
    private static long ranges;
    private static int rangeCap;

    private Occlusion() {
    }

    static boolean supported() {
        if (supported == null) {
            supported = TerrainGl.indirectAndStorage();
            if (!supported) {
                Log.info("Terrain: occlusion needs GL 4.3 (storage buffers, indirect multi-draw), not available here");
            } else if (TerrainGl.extensionsFor43()) {
                Log.info("Terrain: GL " + org.lwjgl.opengl.GL11C.glGetString(org.lwjgl.opengl.GL11C.GL_VERSION)
                        + " context with the GL 4.3 pieces as extensions: indirect path on");
            }
        }
        return supported;
    }

    // ---------------------------------------------------------------- build (start of the solid layer)

    /** Whether this frame's lists carry the box test (false: every section in phase 1, plain indirect draws). */
    private static boolean testing;
    private static EarlyDepth earlyDepth;

    // ---------------------------------------------------------------- what the next build can keep
    //
    // Three stages, each redone only when its inputs changed:
    //   gather  walk vanilla's visible list (about 4,700 entries at render distance 12, most of them empty air) into
    //           compact arrays of the sections with meshes: when the list was refilled, shrank, or a section in it
    //           gained or lost its meshes; sections appended by the graph's partial updates are added at the end
    //   lists   commands per layer from the gathered arrays: when the gathered set or any of its sections' ranges
    //           changed (an upload, a resort with a new index count), or the batching mode changed
    //   camera  offsets, boxes, phase 1 and test indices: when the camera, the eye, the hints or the lists changed
    // Commands reach the GPU by CPU writes only, filled again when they changed or the box test switched some on (fillCommands).

    private static Object gList;
    private static int gRefills = -1;
    private static int gSize;
    private static long gStamp;
    private static boolean gatherDirty = true;
    /** A gather that must read every section again (origins moved, layers or the build restarted): no reuse. */
    private static boolean gatherFull = true;
    private static boolean listsDirty = true;
    private static final java.util.ArrayList<SectionData> DIRTY = new java.util.ArrayList<>();
    private static int[] ox = new int[1024];
    private static int[] oy = new int[1024];
    private static int[] oz = new int[1024];
    private static double lcx = Double.NaN;
    private static double lcy;
    private static double lcz;
    private static double lex;
    private static double ley;
    private static double lez;
    private static boolean lTest;
    private static int lLayers = -1;
    private static boolean[] lByPage = new boolean[0];
    private static boolean hintsChanged;
    static long gathers;
    static long appends;
    static long listBuilds;
    static long cameraPasses;
    static long frames;

    // terrain.faceSkip
    /** Quads the sequential prefix of an opaque page's index arena covers (16^3 blocks with six faces each). */
    static final int PREFIX_QUADS = 24576;
    /** Skip lists built per frame, in quads (sections past it draw their full mesh this frame, which is exact). */
    private static final int SKIP_BUDGET = 65536;
    private static boolean faceSkip;
    private static boolean faceBands;
    private static EarlyDepth interiorView;
    private static long interiorLists;
    private static boolean interior;
    private static final FlightClip clip = new FlightClip();
    private static int cardLayers;
    private static long cardLists;

    // Solid prepares commands for the other layers using their last known shader.
    // A later layer may switch programs before using those commands.
    static boolean compatible(int layer, TerrainShaders.Variant shader) {
        return !clip.uses(layer) && (cardLayers & (1 << layer)) == 0
                || shader != null && shader.stockPosition && !ShaderBridge.packActive();
    }
    private static long bandLists;
    private static long bandExtra;
    private static boolean lFaceSkip;
    /** Eye movement (blocks, per axis) a face pass's decisions stay valid for (they use twice this as extra margin). */
    static final double FACE_SLACK = 1.0;
    /** Reference eye of the last full face pass, and its stamp (sections evaluated against it carry the same stamp). */
    private static double fex = Double.NaN;
    private static double fey;
    private static double fez;
    private static int faceStamp = 1;
    /** Some section's list was not built for lack of time: look again next frame. */
    private static boolean faceBacklog;
    /** Time per frame for building skip lists. */
    private static final long SKIP_NANOS = 60L * 1000;
    private static long skippedNow;
    static long skipLists;
    static long skipListQuads;
    private static long skipScratch;
    private static int skipScratchCap;

    /** Render thread: a section's meshes, ranges or compiled layers changed (lists read them; gather may too). */
    static void sectionChanged(SectionData d) {
        if (d != null && !d.occDirty) {
            d.occDirty = true;
            DIRTY.add(d);
        }
    }

    /** An index upload makes the previous face list stale. Only a translucent resort can patch its existing batch. */
    static boolean sortedChanged(SectionData d, int l) {
        if (d.skipMask[l] >= 0 && d.page[l] != null && d.page[l].indices != null) {
            d.page[l].freeSkip(d.skipStart[l], d.skipCap[l]);
        }
        d.skipMask[l] = -1;
        d.drawMask[l] = 0;
        d.faceEval = 0;
        faceUnkeep(d);
        if (Terrain.reverse[l] && lFaceSkip && gStamp != 0 && d.frameMark == gStamp && d.region != null) {
            // gathered: its command is patched to the new sorted order (count and first index), no list rebuild,
            // and the face pass looks at this section again
            maskChanged(d.frameIdx, l);
            FACE_Q.add(d);
            return true;
        }
        return false;
    }

    // terrain.faceSkip, kept decisions: per gathered section, in contiguous arrays (no section data touched to skip one)
    /** Anything every kept decision depends on beyond the section and the eye (the face skip switch, the layers). */
    private static int faceEpoch = 1;
    /** Mirror of the section's faceEval, or the stamp a full pass found its kept decisions still right for. */
    private static int[] fEv = new int[1024];
    /** The section's kept decisions are settled (SectionData.faceOk for this epoch). */
    private static boolean[] fOk = new boolean[1024];
    /** Their eye (x, y, z) and plane bounds (SectionData.okB). */
    private static double[] fEye = new double[3 * 1024];
    private static final int FACE_BOUNDS = FaceBins.BOUNDS;
    private static float[] fB = new float[FACE_BOUNDS * 1024];
    static long faceKept;
    /** Sections a full pass for a new reference eye evaluated, and of them how many had settled decisions. */
    static long faceEvalNew;
    static long faceEvalSettled;

    /** Per gathered section: its geometry's union box (SectionData.unionBounds), copied where its data is read. */
    private static boolean[] uHas = new boolean[1024];
    private static float[] uB = new float[6 * 1024];

    private static boolean holdCommands;

    static long surfaceStamp() {
        if (!interior || secCount == 0) return 0;
        return testing ? -gStamp : gStamp;
    }

    static boolean unchangedCommands() {
        return !testing || holdCommands;
    }

    // Bounds stay valid for one block of translation with the same matrix.
    // The expansion covers the resulting movement in homogeneous space.
    static double surfaceTop;
    private static final DistantSurface.Cone surfaceCone = new DistantSurface.Cone();
    static double surfaceDepth(double x, double y, double z, org.joml.Matrix4fc m) {
        if (!surfaceCone.set(m)) return 0;
        double min = Double.POSITIVE_INFINITY, top = -1;
        double guardW = 1.1 * Math.max(Math.abs(m.m03()), Math.max(Math.abs(m.m13()), Math.abs(m.m23()))) + .05;
        double guardY = 1.1 * Math.max(Math.abs(m.m01()), Math.max(Math.abs(m.m11()), Math.abs(m.m21()))) + .05;
        for (int i = 0; i < secCount; i++) {
            if (!uHas[i]) return 0;
            int o = 6 * i;
            double hx = (uB[o + 3] - uB[o]) * .5;
            double hy = (uB[o + 4] - uB[o + 1]) * .5;
            double hz = (uB[o + 5] - uB[o + 2]) * .5;
            double a = ox[i] - x + uB[o] + hx;
            double b = oy[i] - y + uB[o + 1] + hy;
            double c = oz[i] - z + uB[o + 2] + hz;
            double w = m.m03()*a + m.m13()*b + m.m23()*c + m.m33();
            double wy = Math.abs(m.m03())*hx + Math.abs(m.m13())*hy + Math.abs(m.m23())*hz + guardW;
            double high = w + wy;
            if (high <= 0) continue;
            double upper = m.m01()*a + m.m11()*b + m.m21()*c + m.m31()
                    + Math.abs(m.m01())*hx + Math.abs(m.m11())*hy + Math.abs(m.m21())*hz + guardY;
            if (upper < -high) continue;
            double low = Math.max(w - wy, surfaceCone.lower(a, b, c, hx, hy, hz));
            if (low > high) continue;
            if (!(low > 12)) return 0;
            min = Math.min(min, low);
            top = Math.max(top, upper / (upper < 0 ? high : low));
        }
        surfaceTop = top;
        return Double.isFinite(min) && Double.isFinite(top) ? min : 0;
    }

    private static void unionAt(int i, SectionData d) {
        float[] b = d.unionBounds();
        uHas[i] = b != null;
        if (b != null) {
            System.arraycopy(b, 0, uB, 6 * i, 6);
        }
    }

    /** A section's kept decisions no longer hold (it changed, or its order did). */
    private static void faceUnkeep(SectionData d) {
        d.faceOk = false;
        if (gStamp != 0 && d.frameMark == gStamp && d.frameIdx < secCount && secs[d.frameIdx] == d) {
            fOk[d.frameIdx] = false;
            if (d.faceEval == 0) {
                fEv[d.frameIdx] = 0;
            }
        }
    }

    /** Sections to look at again in the next face pass without a scan of every section (uploads, resorts). */
    private static final java.util.ArrayList<SectionData> FACE_Q = new java.util.ArrayList<>();
    private static boolean gatheredNow;
    private static boolean relativeOffsets;
    private static double originX, originY, originZ;
    private static float eyeDeltaX, eyeDeltaY, eyeDeltaZ;
    static long tablesKept;

    static void setOffset(com.mojang.blaze3d.shaders.Uniform uniform) {
        uniform.set(eyeDeltaX, eyeDeltaY, eyeDeltaZ);
    }
    static long facePasses;
    static long faceScans;

    /** Render thread: something every gathered entry depends on changed (a section moved or went away, a restart). */
    static void gatherChanged() {
        gatherDirty = true;
        gatherFull = true;
    }

    // ---------------------------------------------------------------- draw entry cache (buildList)
    //
    // A section layer's draw entry (count, first index, base vertex, kind, page, region) as buildList computed it, kept
    // per RenderSection index so a list build after a gather reads it from here instead of from the section's data.
    // Dropped when anything it was read from may have changed: the dirty list (uploads, frees, resorts that are not
    // patched, moves), a patched mask or order (maskChanged), a page gaining its sequential prefix, the face skip switch,
    // the layers, a full gather.

    private static int eLayers;
    private static int[] eValid = new int[0];
    /** Per gathered section: its RenderSection's index. */
    private static int[] sIdx = new int[1024];
    static long entriesKept;
    static long entriesRead;
    static long entriesVerified;
    static long entriesWrong;

    /** A page is switching to wide indices. Only its generated lists refer to the old arena. */
    static void discardFaceLists(Pages.Page page) {
        int l = page.pool.layer;
        for (Region region : Terrain.regions()) {
            for (SectionData d : region.members) {
                if (d == null || d.page[l] != page) continue;
                d.skipMask[l] = -1;
                d.drawMask[l] = 0;
                d.faceEval = 0;
                d.faceOk = false;
            }
        }
        // An upload between layer draws must not reuse commands for the old element buffer.
        builtFrame = -1;
        gatherChanged();
    }

    /** Vanilla's emptiness test per owned layer, for the store's sections that hold that layer. */
    private static int mask(RenderSection s, SectionData d, RenderType[] types) {
        int mask = 0;
        SectionRenderDispatcher.CompiledSection c = null;
        boolean[] owned = Terrain.owned;
        for (int l = 0; l < Terrain.LAYERS; l++) {
            if (d.vCount[l] != 0 && owned[l]) {
                if (c == null) {
                    c = s.getCompiled();
                }
                if (!c.isEmpty(types[l])) {
                    mask |= 1 << l;
                }
            }
        }
        return mask;
    }

    /** Builds every layer's commands for this frame. False = draw this frame without occlusion. */
    static boolean build(ObjectArrayList<RenderSection> list, RenderType[] types, double camX, double camY, double camZ,
                         double eyeX, double eyeY, double eyeZ, boolean test) {
        builtFrame = -1;
        testing = test;
        if (Terrain.solidIndex < 0) {
            return false;
        }
        if (program != 0 && programLayers != Terrain.LAYERS) {
            delete(); // layer count changed: new program and tables
        }
        if (program == 0 && !init()) {
            return false;
        }
        frames++;
        long t0 = System.nanoTime();
        hintsChanged = false;
        collect();
        long t1 = System.nanoTime();
        int layers = Terrain.LAYERS;
        if (layers != lLayers) {
            lLayers = layers;
            gatherDirty = true;
            lByPage = new boolean[layers];
            faceEpoch++;
            gatherFull = true;
        }
        // sections whose data changed: kept in place when they are gathered and still drawable
        for (int k = 0; k < DIRTY.size(); k++) {
            SectionData d = DIRTY.get(k);
            d.occDirty = false;
            faceUnkeep(d);
            if (d.frameMark == gStamp && gStamp != 0) {
                if (d.region == null || d.empty()) {
                    gatherDirty = true; // gone: walk again
                } else {
                    layerMask[d.frameIdx] = mask(secObj[d.frameIdx], d, types);
                    unionAt(d.frameIdx, d);
                    listsDirty = true;
                    FACE_Q.add(d);
                }
            } else if (d.region != null && !d.empty()) {
                gatherDirty = true; // may sit in the list without having been gathered
            }
        }
        DIRTY.clear();
        // gather
        int n = list.size();
        int refills = ee.vance.antimatter.frame.VisibleSections.refills();
        boolean camMoved = camX != lcx || camY != lcy || camZ != lcz;
        gatheredNow = false;
        if (gatherDirty || list != gList || refills != gRefills || n < gSize) {
            gatheredNow = true;
            // the list was refilled (a turn of the camera, a graph update) or sections got or lost meshes: sections
            // gathered last time keep what was read from them (their layer mask is kept current by the dirty list; a
            // moved origin comes through gatherChanged, which reads everything again)
            boolean reuse = !gatherFull && list == gList && gStamp != 0 && types == gTypes
                    && java.util.Arrays.equals(Terrain.owned, gOwned);
            long oldStamp = gStamp;
            if (reuse) {
                keepOld();
            }
            gStamp = Terrain.nextStamp();
            secCount = 0;
            boolean same = false;
            if (reuse) {
                same = regather(list, n, types, oldStamp);
            } else {
                gatherFrom(list, 0, n, types);
            }
            gTypes = types;
            gOwned = Terrain.owned.clone();
            gatherDirty = false;
            gatherFull = false;
            if (same) {
                // the same sections at the same places with the same values (a section meshed outside the list, a
                // refill with the same content): the lists, boxes and passes of the last gather are this gather's
                gatheredNow = false;
                gathersSame++;
            } else {
                listsDirty = true;
                camMoved = true;
            }
            gathers++;
        } else if (n > gSize) {
            int before = secCount;
            gatherFrom(list, gSize, n, types); // partial graph updates append: vanilla draws them last
            if (secCount != before) {
                listsDirty = true;
                camMoved = true;
                gatheredNow = true;
            }
            appends++;
        }
        gList = list;
        gRefills = refills;
        gSize = n;
        long t2 = System.nanoTime();
        // lists
        boolean pagesChanged = false;
        boolean relative = Terrain.format() == Terrain.FORMAT_FIXED;
        for (int l = 0; l < layers; l++) {
            boolean bp = Terrain.owned[l] && pageBatches(l);
            if (bp && !TerrainShaders.current(l).inst.relativeOffsets) relative = false;
            if (bp != lByPage[l]) {
                lByPage[l] = bp;
                pagesChanged = true;
            }
        }
        boolean eyeMoved = eyeX != lex || eyeY != ley || eyeZ != lez;
        boolean skip = ee.vance.antimatter.core.Feature.TERRAIN_FACE_SKIP.on() && Terrain.eyeExact() && TerrainGl.cullsBackCcw();
        boolean pack = ShaderBridge.packActive();
        boolean bands = FaceBands.ENABLED && skip && !pack;
        int stock = 0;
        int sorted = 0;
        if (Terrain.eyeExact() && !pack) {
            for (int l = 0; l < layers; l++) {
                if (!Terrain.owned[l]) continue;
                var shader = TerrainShaders.current(l);
                if (shader == null || !shader.stockPosition) continue;
                if (Terrain.orderFree[l]) stock |= 1 << l;
                // A separate sorted command can be disabled in place without changing draw order.
                else if (Terrain.reverse[l] && !Feature.TERRAIN_MERGE_BLENDED.on()) sorted |= 1 << l;
            }
        }
        int cards = skip && !bands ? stock & ~(1 << Terrain.solidIndex) : 0;
        boolean closed = false;
        if (skip && !pack && !FaceBands.ENABLED
                && EarlyDepth.perspective(ScreenRect.matrix())) {
            if (interiorView == null) interiorView = new EarlyDepth();
            closed = interiorView.eligible();
        }
        if (skip != lFaceSkip || bands != faceBands || cards != cardLayers || closed != interior) {
            // The gathered array can outlive a shader switch. The epoch covers later gathers,
            // while these decisions have already been copied out of their SectionData.
            if (bands != faceBands || cards != cardLayers || closed != interior) java.util.Arrays.fill(fOk, 0, secCount, false);
            interior = closed;
            cardLayers = cards;
            faceBands = bands;
            lFaceSkip = skip;
            listsDirty = true;
            fex = Double.NaN; // a full pass against a new reference before any list is used again
            faceEpoch++;
        }
        faceSkip = skip;
        if (skip) {
            // masks are decided with a slack of 2 * FACE_SLACK blocks: valid while the eye stays within FACE_SLACK of the
            // reference eye of the last full pass, so a full pass runs only when the eye has moved that far; in
            // between only sections not yet evaluated against this reference (new, or re-uploaded) are looked at
            boolean full = Math.abs(eyeX - fex) >= FACE_SLACK || Math.abs(eyeY - fey) >= FACE_SLACK || Math.abs(eyeZ - fez) >= FACE_SLACK
                    || Double.isNaN(fex);
            if (full) {
                fex = eyeX;
                fey = eyeY;
                fez = eyeZ;
                faceStamp++;
            }
            boolean scanAll = full || gatheredNow;
            if (scanAll || !FACE_Q.isEmpty() || faceBacklog) {
                facePass(eyeX, eyeY, eyeZ, scanAll);
            }
        }
        FACE_Q.clear();
        // commands changed in place (face pass masks, resorts): patched unless the lists are built again anyway
        if (patchCount > 0 && !listsDirty && !applyPatches()) {
            listsDirty = true;
        }
        patchCount = 0;
        boolean rebuild = listsDirty || pagesChanged || ee.vance.antimatter.core.Feature.TERRAIN_MERGE_BLENDED.on();
        if (rebuild) {
            buildLists();
            listsDirty = false;
            listBuilds++;
        }
        boolean orderChanged = (earlyDepth != null || Feature.TERRAIN_EARLY_DEPTH.on())
                && depthOrder(camX, camY, camZ, rebuild);
        long t3 = System.nanoTime();
        // camera, phases, test boxes
        // a shader pack draws its own fog at its own distances: every section in the render distance draws
        boolean fog = ee.vance.antimatter.core.Feature.TERRAIN_FOG_CULL.on() && !pack;
        float fogEnd = RenderSystem.getShaderFogEnd();
        boolean fogSphere = RenderSystem.getShaderFogShape() == com.mojang.blaze3d.shaders.FogShape.SPHERE;
        boolean fogChanged = fog != lFog || fog && (fogEnd != lFogEnd || fogSphere != lFogSphere);
        lFog = fog;
        lFogEnd = fogEnd;
        lFogSphere = fogSphere;
        // Hold integral section positions until the camera crosses a block.
        // Only the fractional translation changes inside that block.
        double x0 = relative ? Math.rint(camX) : camX;
        double y0 = relative ? Math.rint(camY) : camY;
        double z0 = relative ? Math.rint(camZ) : camZ;
        boolean offsets = rebuild || gatheredNow || relativeOffsets != relative
                || x0 != originX || y0 != originY || z0 != originZ;
        originX = x0;
        originY = y0;
        originZ = z0;
        relativeOffsets = relative;
        eyeDeltaX = (float) (x0 - camX);
        eyeDeltaY = (float) (y0 - camY);
        eyeDeltaZ = (float) (z0 - camZ);
        if (offsets) offsetPass(x0, y0, z0);
        else if (camMoved) tablesKept++;
        // boxes: relative to an anchor, recomputed only when the eye has moved ANCHOR_R from it (or the sections changed)
        boolean reanchor = rebuild || fogChanged || Double.isNaN(aex) || Math.abs(eyeX - aex) > ANCHOR_R
                || Math.abs(eyeY - aey) > ANCHOR_R || Math.abs(eyeZ - aez) > ANCHOR_R
                || Math.abs(camX - acx) > ANCHOR_R || Math.abs(camY - acy) > ANCHOR_R || Math.abs(camZ - acz) > ANCHOR_R;
        boolean boxesChanged = updateBoxes(reanchor, test, camX, camY, camZ, eyeX, eyeY, eyeZ);
        int clipLayers = !test && Terrain.movingFast && Feature.TERRAIN_OCCLUSION.on() ? stock | sorted : 0;
        boolean clipChanged = clip.update(clipLayers, ScreenRect.matrix(), camX, camY, camZ,
                rebuild || gatheredNow, secCount, secs, layerMask, ox, oy, oz);
        // which sections draw in phase 1 and which are tested: when hints, boxes or the test changed, and every 8th
        // frame so visible sections take their turns. Once a whole round of turns (HINT_REFRESH passes, every visible
        // section tested once) went by with nothing changed, the turns stop until something does: the lists, phases and
        // tests of the last pass are kept. Which sections a pass tests never changes the image (any untested section
        // draws, any tested one draws when its box passes), only how much the GPU draws; a changed hint, camera, list
        // or test brings the turns back at once.
        boolean trigger = clipChanged || reanchor || hintsChanged || test != lTest || solidPatched;
        if (trigger) {
            quietPasses = 0;
        }
        boolean turn = test && (frames & 7) == 0 && quietPasses < HINT_REFRESH;
        boolean cam = trigger || turn;
        if (cam) {
            if (!trigger) {
                quietPasses++;
            }
            int direct = testPass(test);
            instances(direct);
            lTest = test;
            cameraPasses++;
        } else if (orderChanged) {
            // Keep the same visible hints, test rotation and phase membership. Only the solid
            // commands and their phase 2 range offsets can have moved.
            solidPhases(listBase[Terrain.solidIndex + 1] - listBase[0]);
            cmdsDirty = true;
        } else if (test && (frames & 7) == 0) {
            settledTurns++;
        }
        lcx = camX;
        lcy = camY;
        lcz = camZ;
        lex = eyeX;
        ley = eyeY;
        lez = eyeZ;
        delta[0] = (float) (acx - camX);
        delta[1] = (float) (acy - camY);
        delta[2] = (float) (acz - camZ);
        long t4 = System.nanoTime();
        feedbackDirty = cam || offsets || camMoved || eyeMoved || boxesChanged || cmdsDirty || checkedEpoch != Arena.epoch;
        // A stationary surface includes the depth result. Keep its exact
        // indirect visibility switches for water in case an entity intervenes.
        // On a miss drawSolid performs the normal reset before any draw.
        holdCommands = test && !feedbackDirty && !orderChanged && cmdBuf != 0
                && !OcclusionGate.measuring() && DistantSurface.hasStationaryView();
        if (!holdCommands) upload(cam || orderChanged, offsets, boxesChanged);
        long t5 = System.nanoTime();
        long[] occ = Terrain.STATS.occNs;
        long[] win = Terrain.STATS.winOcc;
        occ[0] += t1 - t0;
        occ[1] += t2 - t1;
        occ[2] += t3 - t2;
        occ[3] += (t4 - t3) + (t5 - t4);
        win[0] += t1 - t0;
        win[1] += t2 - t1;
        win[2] += t3 - t2;
        win[3] += (t4 - t3) + (t5 - t4);
        builtFrame = Terrain.frame();
        Terrain.STATS.frameFacingSkipped += skippedNow;
        Terrain.STATS.frameSections += secCount;
        return true;
    }

    /** Appends the sections of list[from, to) that hold meshes to the gathered arrays, in list order. */
    private static void gatherFrom(ObjectArrayList<RenderSection> list, int from, int to, RenderType[] types) {
        for (int k = from; k < to; k++) {
            RenderSection s = list.get(k);
            SectionData d = ((TerrainSection) s).antimatter$terrain();
            if (d == null || d.region == null || d.empty()) {
                continue;
            }
            if (secCount == secs.length) {
                grow();
            }
            int i = secCount++;
            d.frameMark = gStamp;
            d.frameIdx = i;
            secs[i] = d;
            secObj[i] = s;
            sIdx[i] = s.index;
            layerMask[i] = mask(s, d, types);
            BlockPos o = s.getOrigin();
            ox[i] = o.getX();
            oy[i] = o.getY();
            oz[i] = o.getZ();
            unionAt(i, d);
            fEv[i] = d.faceEval;
            boolean ok = d.faceOk && d.faceOkEpoch == faceEpoch && d.okMask == layerMask[i];
            fOk[i] = ok;
            if (ok) {
                fEye[3 * i] = d.okEx;
                fEye[3 * i + 1] = d.okEy;
                fEye[3 * i + 2] = d.okEz;
                System.arraycopy(d.okB, 0, fB, FACE_BOUNDS * i, FACE_BOUNDS);
            }
        }
    }

    // gather reuse: what the last gather read from each section, kept while a refilled list is gathered again
    private static RenderType[] gTypes;
    private static boolean[] gOwned = new boolean[0];
    private static int kCount;
    private static int[] kMask = new int[1024];
    private static int[] kx = new int[1024];
    private static int[] ky = new int[1024];
    private static int[] kz = new int[1024];
    private static int[] kEv = new int[1024];
    private static boolean[] kOk = new boolean[1024];
    private static double[] kEye = new double[3 * 1024];
    private static float[] kB = new float[FACE_BOUNDS * 1024];
    private static boolean[] kuHas = new boolean[1024];
    private static int[] kIdx = new int[1024];
    private static float[] kuB = new float[6 * 1024];
    static long regathered;
    /** Gathers that found exactly the last gather (nothing rebuilt after them). */
    static long gathersSame;
    static long regatherKept;

    /** The last gather's per section values, before a new gather overwrites them. */
    private static void keepOld() {
        int n = secCount;
        if (kMask.length < n) {
            int c = Math.max(n, kMask.length * 2);
            kMask = new int[c];
            kx = new int[c];
            ky = new int[c];
            kz = new int[c];
            kEv = new int[c];
            kOk = new boolean[c];
            kEye = new double[3 * c];
            kB = new float[FACE_BOUNDS * c];
            kuHas = new boolean[c];
            kuB = new float[6 * c];
            kIdx = new int[c];
        }
        System.arraycopy(layerMask, 0, kMask, 0, n);
        System.arraycopy(ox, 0, kx, 0, n);
        System.arraycopy(oy, 0, ky, 0, n);
        System.arraycopy(oz, 0, kz, 0, n);
        System.arraycopy(fEv, 0, kEv, 0, n);
        System.arraycopy(fOk, 0, kOk, 0, n);
        System.arraycopy(fEye, 0, kEye, 0, 3 * n);
        System.arraycopy(fB, 0, kB, 0, FACE_BOUNDS * n);
        System.arraycopy(uHas, 0, kuHas, 0, n);
        System.arraycopy(uB, 0, kuB, 0, 6 * n);
        System.arraycopy(sIdx, 0, kIdx, 0, n);
        kCount = n;
    }

    /**
     * gatherFrom over the whole list, taking a section's values from the last gather when it was in it. True when the
     * result is the last gather exactly: the same sections at the same indices, none added or left out.
     */
    private static boolean regather(ObjectArrayList<RenderSection> list, int n, RenderType[] types, long oldStamp) {
        regathered++;
        boolean same = true;
        for (int k = 0; k < n; k++) {
            RenderSection s = list.get(k);
            SectionData d = ((TerrainSection) s).antimatter$terrain();
            if (d == null || d.region == null || d.empty()) {
                continue;
            }
            int oi = d.frameMark == oldStamp && d.frameIdx < kCount ? d.frameIdx : -1;
            if (oi < 0) {
                // not in the last gather (or a second entry of the list): read as gatherFrom does
                gatherFrom(list, k, k + 1, types);
                same = false;
                continue;
            }
            if (secCount == secs.length) {
                grow();
            }
            int i = secCount++;
            if (oi != i) {
                same = false;
            }
            d.frameMark = gStamp;
            d.frameIdx = i;
            secs[i] = d;
            secObj[i] = s;
            sIdx[i] = kIdx[oi];
            layerMask[i] = kMask[oi];
            ox[i] = kx[oi];
            oy[i] = ky[oi];
            oz[i] = kz[oi];
            fEv[i] = kEv[oi];
            fOk[i] = kOk[oi];
            fEye[3 * i] = kEye[3 * oi];
            fEye[3 * i + 1] = kEye[3 * oi + 1];
            fEye[3 * i + 2] = kEye[3 * oi + 2];
            System.arraycopy(kB, FACE_BOUNDS * oi, fB, FACE_BOUNDS * i, FACE_BOUNDS);
            uHas[i] = kuHas[oi];
            System.arraycopy(kuB, 6 * oi, uB, 6 * i, 6);
            regatherKept++;
        }
        return same && secCount == kCount;
    }

    private static boolean lFog;
    private static float lFogEnd = Float.NaN;
    private static boolean lFogSphere;
    static int fogCulled;

    /** Every point of the box (camera relative) has a fog distance at or past {@code end} (vanilla's fog_distance). */
    private static boolean fogged(double x0, double y0, double z0, double x1, double y1, double z1, double end, boolean sphere) {
        double dx = Math.max(0, Math.max(x0, -x1));
        double dy = Math.max(0, Math.max(y0, -y1));
        double dz = Math.max(0, Math.max(z0, -z1));
        if (sphere) {
            return dx * dx + dy * dy + dz * dz >= end * end;
        }
        // cylinder: max(length(xz), |y|) for every point is at least end when either part is, over the whole box
        return dx * dx + dz * dz >= end * end || dy >= end;
    }

    /** Visible sections re-test their hint every this many test passes (power of two): each test pass checks 1/32 of them, so their boxes (most of the test's passing fragments) cost little. */
    private static final int HINT_REFRESH = 32;
    private static int rotation;
    /** Turn passes in a row that nothing else asked for (no changed hint, camera, list or test since the last). */
    private static int quietPasses;
    /** Turns skipped because the last round changed nothing. */
    static long settledTurns;

    // anchor of the test boxes: the camera and eye when the boxes were made; boxes are relative to the camera there
    static final double ANCHOR_R = 4;
    private static double acx = Double.NaN;
    private static double acy;
    private static double acz;
    private static double aex = Double.NaN;
    private static double aey;
    private static double aez;
    private static final float[] delta = new float[3];
    private static long secBoxes;
    private static int secBoxCap;
    private static boolean[] forcedA = new boolean[1024];
    private static boolean[] fogA = new boolean[1024];
    private static long testList;
    private static int testCap;
    private static int testBuf;
    static long boxPasses;

    /** The camera offset of every gathered section: the floats vanilla uploads as ChunkOffset. */
    private static void offsetPass(double camX, double camY, double camZ) {
        int n = secCount;
        Terrain.SecOffsets.ensure(n);
        for (int i = 0; i < n; i++) {
            Terrain.SecOffsets.put(i, (float) ((double) ox[i] - camX), (float) ((double) oy[i] - camY), (float) ((double) oz[i] - camZ));
        }
    }

    /**
     * Fast travel and the occlusion gate can suspend box testing for many frames. Keep the same anchor
     * schedule for fog and for the first test after the pause. Return whether the GPU needs new boxes.
     */
    static boolean updateBoxes(boolean reanchor, boolean test, double camX, double camY, double camZ,
                               double eyeX, double eyeY, double eyeZ) {
        if (reanchor) {
            acx = camX;
            acy = camY;
            acz = camZ;
            aex = eyeX;
            aey = eyeY;
            aez = eyeZ;
        }
        boolean boxes = test && (reanchor || !lTest);
        if (boxes || reanchor && lFog) {
            boxPass(boxes, acx, acy, acz, aex, aey, aez);
            boxPasses++;
        }
        return boxes;
    }

    /**
     * Test boxes of every gathered section, relative to the camera now (the anchor); the box shader adds the
     * anchor-to-camera offset of each frame. They stay valid while the eye and camera move less than ANCHOR_R (per
     * axis) from here: the margin assumes an eye up to 2 * ANCHOR_R farther away, sections whose box the eye could come
     * within 0.5 blocks of are drawn without a test, and fog culling (on by default) needs the box beyond the fog end by
     * 2 * ANCHOR_R. Larger boxes are conservative: anything visible still passes.
     */
    private static void boxPass(boolean boxes, double camX, double camY, double camZ, double eyeX, double eyeY, double eyeZ) {
        int n = secCount;
        if (boxes && secBoxCap < n) {
            secBoxCap = Math.max(n * 2, 1024);
            secBoxes = MemoryUtil.nmemRealloc(secBoxes, 32L * secBoxCap);
        }
        double fogEnd = lFog ? lFogEnd + 0.01 + 2 * ANCHOR_R : Double.POSITIVE_INFINITY;
        double r = ANCHOR_R;
        float[] ub = uB;
        for (int i = 0; i < n; i++) {
            long p = secBoxes + 32L * i;
            if (!uHas[i]) {
                fogA[i] = false;
                if (boxes) {
                    forcedA[i] = true;
                    MemoryUtil.memSet(p, 0, 32);
                }
                continue;
            }
            int o6 = 6 * i;
            double x0 = ox[i] + ub[o6];
            double y0 = oy[i] + ub[o6 + 1];
            double z0 = oz[i] + ub[o6 + 2];
            double x1 = ox[i] + ub[o6 + 3];
            double y1 = oy[i] + ub[o6 + 4];
            double z1 = oz[i] + ub[o6 + 5];
            fogA[i] = lFog && fogged(x0 - camX, y0 - camY, z0 - camZ, x1 - camX, y1 - camY, z1 - camZ, fogEnd, lFogSphere);
            if (!boxes) {
                continue;
            }
            // the near plane must not clip the box: an eye that can come within 0.5 blocks means always drawn
            double near = 0.5 + r;
            forcedA[i] = eyeX > x0 - near && eyeX < x1 + near && eyeY > y0 - near && eyeY < y1 + near && eyeZ > z0 - near && eyeZ < z1 + near;
            // margin: 1/16 block plus 0.2% of the distance (stays ahead of float and depth rounding far away), for an
            // eye up to 2 * ANCHOR_R farther than this one
            double dx = Math.max(Math.max(x0 - eyeX, eyeX - x1), 0);
            double dy = Math.max(Math.max(y0 - eyeY, eyeY - y1), 0);
            double dz = Math.max(Math.max(z0 - eyeZ, eyeZ - z1), 0);
            double pad = 0.0625 + 0.002 * (Math.sqrt(dx * dx + dy * dy + dz * dz) + 2 * r);
            MemoryUtil.memPutFloat(p, (float) (x0 - pad - camX));
            MemoryUtil.memPutFloat(p + 4, (float) (y0 - pad - camY));
            MemoryUtil.memPutFloat(p + 8, (float) (z0 - pad - camZ));
            MemoryUtil.memPutFloat(p + 12, 0f);
            MemoryUtil.memPutFloat(p + 16, (float) (x1 + pad - camX));
            MemoryUtil.memPutFloat(p + 20, (float) (y1 + pad - camY));
            MemoryUtil.memPutFloat(p + 24, (float) (z1 + pad - camZ));
            MemoryUtil.memPutFloat(p + 28, 0f);
        }
    }

    /** Classify sections and return how many solid commands will draw in phase 1. */
    private static int testPass(boolean test) {
        int direct = 0;
        int[] count = posCount[0];
        tested = 0;
        rotation++;
        fogCulled = 0;
        int n = secCount;
        int tail = n;
        if (test && testCap < n) {
            testCap = Math.max(n * 2, 1024);
            testList = MemoryUtil.nmemRealloc(testList, 4L * testCap);
        }
        for (int i = 0; i < n; i++) {
            if (lFog && fogA[i]) {
                phase1[i] = false;
                testIndex[i] = -1;
                fogCulled++;
                continue;
            }
            boolean forced = !test || forcedA[i];
            phase1[i] = forced || secs[i].visibleHint;
            if (phase1[i]) {
                direct += count[i];
                // A visible section can take a turn refreshing its hint, but still draws only in phase 1.
                testIndex[i] = -1;
                if (!forced && ((i + rotation) & (HINT_REFRESH - 1)) == 0) {
                    MemoryUtil.memPutInt(testList + 4L * --tail, i);
                }
                continue;
            }
            int t = tested++;
            testIndex[i] = t;
            MemoryUtil.memPutInt(testList + 4L * t, i);
        }
        // Compact the small refresh tail after the candidates. Each section went into at most one end,
        // so the destination never overtakes the source. No allocation or second walk over the sections.
        candidates = tested;
        while (tail < n) {
            int i = MemoryUtil.memGetInt(testList + 4L * tail++);
            testIndex[i] = tested;
            MemoryUtil.memPutInt(testList + 4L * tested++, i);
        }
        return direct;
    }

    /** Opaque lists regenerate sequential triangles. An explicit order is only filterable by the sorted path. */
    static boolean canFilter(SectionData d, int layer, boolean sorted) {
        if (!sorted) return d.iStart[layer] < 0;
        return d.iStart[layer] >= 0 && d.qbins[layer] != null && d.lastIndices[layer] != null;
    }

    /**
     * terrain.faceSkip: which facing bins of each gathered opaque section layer can face the eye now, and the draw each
     * uses: the full mesh (the page's sequential prefix) or an index list in vanilla's quad order without the bins the
     * eye is clearly behind. A list that still holds every bin now needed is kept (the extra quads are culled by the GPU
     * as in vanilla); a missing list is built within a per-frame budget, the full mesh is drawn until then.
     */
    private static void facePass(double ex, double ey, double ez, boolean scanAll) {
        facePasses++;
        if (scanAll) {
            faceScans++;
        }
        long spent = 0;
        int budget = SKIP_BUDGET;
        faceBacklog = false;
        boolean[] free = Terrain.orderFree;
        // lists left over from earlier frames of this reference eye first (decided already, only the build was late)
        if (pendStamp != faceStamp) {
            for (int k = 0; k < pendN; k++) {
                pendD[k] = null;
            }
            pendN = 0;
            pendStamp = faceStamp;
        }
        int keep = 0;
        for (int k = 0; k < pendN; k++) {
            SectionData d = pendD[k];
            int l = pendL[k];
            int want = pendWant[k];
            pendD[k] = null;
            if (d.region == null || d.faceEval != faceStamp || d.frameMark != gStamp || d.qbins[l] == null
                    || d.page[l] == null || !canFilter(d, l, Terrain.reverse[l])) {
                continue; // gone, re-uploaded (decided again below) or no longer gathered
            }
            if (spent > SKIP_NANOS || budget <= 0) {
                pendD[keep] = d;
                pendL[keep] = l;
                pendWant[keep] = want;
                keep++;
                continue;
            }
            long t = System.nanoTime();
            int quads = d.vCount[l] / 4;
            if (build(d, l, want, quads, d.drawMask[l])) {
                d.drawMask[l] = want;
                maskChanged(d.frameIdx, l);
            }
            budget -= quads;
            spent += System.nanoTime() - t;
        }
        pendN = keep;
        int qn = scanAll ? secCount : FACE_Q.size();
        float[] nb = FACE_B;
        for (int q = 0; q < qn; q++) {
            SectionData d;
            int i;
            if (scanAll) {
                i = q;
                if (fEv[i] == faceStamp) {
                    continue; // decided (or found still right) against this reference eye already
                }
                // kept decisions: every bin decision is the same at this reference eye as where they were made, and
                // they left nothing to do; a second evaluation would change nothing, so the section is not touched
                if (fOk[i] && FaceBins.same(ox[i], oy[i], oz[i], fB, FACE_BOUNDS * i, fEye[3 * i], fEye[3 * i + 1], fEye[3 * i + 2], fex, fey, fez)) {
                    fEv[i] = faceStamp;
                    faceKept++;
                    continue;
                }
                faceEvalNew++;
                if (fOk[i]) {
                    faceEvalSettled++;
                }
                d = secs[i];
            } else {
                d = FACE_Q.get(q);
                if (gStamp == 0 || d.frameMark != gStamp || d.region == null) {
                    continue;
                }
                i = d.frameIdx;
                if (fEv[i] == faceStamp && d.faceEval != 0) {
                    continue; // found still right by this reference's full pass (its faceEval is older)
                }
            }
            if (d.faceEval == faceStamp) {
                continue; // decided against this reference eye already (an upload resets it)
            }
            d.faceEval = faceStamp;
            fEv[i] = faceStamp;
            boolean settled = true;
            FaceBins.clear(nb);
            int m = layerMask[i];
            for (int l = 0; l < Terrain.LAYERS; l++) {
                boolean sorted = Terrain.reverse[l];
                if ((m & (1 << l)) == 0 || !(free[l] || sorted)) {
                    continue;
                }
                Pages.Page pg = d.page[l];
                byte[] qb = d.qbins[l];
                if (pg == null || !canFilter(d, l, sorted)) {
                    continue;
                }
                if (!sorted && pg.prefixQuads == 0 && !pg.ensureFacePrefix()) {
                    continue; // drawn through the shared quad indices, no skipping
                }
                int quads = d.vCount[l] / 4;
                int present = d.binsPresent[l];
                int want = 0;
                if (qb != null) {
                    int vis = visibleBins(d, l, ox[i], oy[i], oz[i], fex, fey, fez) & present;
                    want = !sorted && (faceBands || (cardLayers & (1 << l)) != 0)
                            ? FaceBands.selection(vis, present) : (vis == present ? 0 : vis);
                    FaceBins.widen(nb, d.planes[l]);
                    if (l == Terrain.solidIndex && !FaceBands.ENABLED) {
                        if ((present & SolidInterior.MASK) != 0) SolidInterior.widen(nb);
                        else if ((present & SolidInterior.SLICES) != 0) SolidInterior.widenSlices(nb, present);
                    }
                }
                boolean must = !sorted && quads > pg.prefixQuads;
                if (want == 0 && must) {
                    want = present == 0 ? 1 : present; // the prefix is too short: a full list of its own
                }
                int cur = d.drawMask[l];
                if (want == cur) {
                    continue;
                }
                // Once the camera clears a dense section, retire the near list on the normal
                // budget. Keeping the superset forever would negate the exterior selection.
                boolean leaving = interior && l == Terrain.solidIndex && (cur & SolidInterior.MASK) != 0
                        && (want & SolidInterior.MASK) == 0;
                if (!leaving && cur != 0 && want != 0 && (want & ~cur) == 0 && !must) {
                    continue; // the list in use draws every bin needed now (and a few the GPU culls): still exact
                }
                if (want == 0) {
                    d.drawMask[l] = 0;
                    maskChanged(i, l);
                    continue;
                }
                if (d.skipMask[l] == want) {
                    d.drawMask[l] = want;
                    maskChanged(i, l);
                    continue;
                }
                if (!must && (budget < quads || spent > SKIP_NANOS)) {
                    // build later (only list building counts against the time): the full mesh until then
                    if (cur != 0 && (want & ~cur) != 0) {
                        d.drawMask[l] = 0; // its list lacks a bin that faces the eye now
                        maskChanged(i, l);
                    }
                    pend(d, l, want);
                    settled = false;
                    continue;
                }
                long t = System.nanoTime();
                if (build(d, l, want, quads, cur)) {
                    d.drawMask[l] = want;
                    maskChanged(i, l);
                } else {
                    if (cur != 0) {
                        d.drawMask[l] = 0;
                        maskChanged(i, l);
                    }
                    settled = false; // the next evaluation tries the build again
                }
                budget -= quads;
                spent += System.nanoTime() - t;
            }
            // what a second evaluation against an eye with the same bin decisions would find: nothing left to do
            d.faceOk = settled;
            fOk[i] = settled;
            if (settled) {
                d.faceOkEpoch = faceEpoch;
                d.okMask = m;
                d.okEx = fex;
                d.okEy = fey;
                d.okEz = fez;
                System.arraycopy(nb, 0, d.okB, 0, FACE_BOUNDS);
                fEye[3 * i] = fex;
                fEye[3 * i + 1] = fey;
                fEye[3 * i + 2] = fez;
                System.arraycopy(nb, 0, fB, FACE_BOUNDS * i, FACE_BOUNDS);
            }
        }
        faceBacklog = pendN > 0;
    }

    private static final float[] FACE_B = new float[FACE_BOUNDS];

    private static SectionData[] pendD = new SectionData[256];
    private static int[] pendL = new int[256];
    private static int[] pendWant = new int[256];
    private static int pendN;
    private static int pendStamp;

    private static void pend(SectionData d, int l, int want) {
        if (pendN == pendD.length) {
            pendD = java.util.Arrays.copyOf(pendD, pendN * 2);
            pendL = java.util.Arrays.copyOf(pendL, pendN * 2);
            pendWant = java.util.Arrays.copyOf(pendWant, pendN * 2);
        }
        pendD[pendN] = d;
        pendL[pendN] = l;
        pendWant[pendN] = want;
        pendN++;
    }

    /** Builds the skip list of one section layer; false when it cannot be built (the layer is then drawn whole). */
    private static boolean build(SectionData d, int l, int want, int quads, int cur) {
        if (Terrain.reverse[l]) {
            return buildSortedSkipList(d, l, want, d.qbins[l], quads);
        }
        buildSkipList(d, l, want, d.qbins[l], quads);
        return true;
    }

    /** Draw masks changed by the face pass since the lists were built: (section index, layer) pairs to patch. */
    private static int[] patches = new int[256];
    private static int patchCount;
    static long patched;

    private static void maskChanged(int i, int l) {
        if (i < secCount && eLayers == Terrain.LAYERS) {
            int ci = sIdx[i] * eLayers + l;
            if (ci < eValid.length) {
                eValid[ci] = 0;
            }
        }
        if (patchCount + 2 > patches.length) {
            patches = java.util.Arrays.copyOf(patches, patches.length * 2);
        }
        patches[patchCount++] = i;
        patches[patchCount++] = l;
    }

    /**
     * Writes the new count and first index of each changed section layer into its command(s) in place: under face skip
     * a section layer is one command whose batch does not depend on its mask, so nothing else moves. False when an
     * entry is not in that form (the lists are built again instead).
     */
    private static boolean applyPatches() {
        cmdsDirty = true;
        int solid = Terrain.solidIndex;
        for (int k = 0; k < patchCount; k += 2) {
            int i = patches[k];
            int l = patches[k + 1];
            if (i >= secCount) {
                return false;
            }
            SectionData d = secs[i];
            int dm = d.drawMask[l];
            boolean sorted = Terrain.reverse[l];
            if (!sorted && d.iStart[l] >= 0) {
                return false; // an opaque custom upload may have changed the batch binding as well as its range
            }
            int count;
            int first;
            if (dm != 0) {
                count = d.skipCount[l];
                first = d.skipStart[l];
            } else if (sorted) {
                count = Math.min(d.iCount[l], d.iValid[l]);
                first = d.iStart[l];
            } else {
                Pages.Page pg = d.page[l];
                if (pg == null || pg.prefixQuads <= 0 || d.vCount[l] / 4 > pg.prefixQuads) {
                    return false;
                }
                count = d.iCount[l];
                first = 0;
            }
            if (l == solid) {
                // the template: solidPhases writes phase 1 and 2 from it on this frame's test pass
                if (i >= posCount[0].length || posCount[0][i] != 1) {
                    return false;
                }
                long p = solidTpl + (long) CMD * posFirst[0][i];
                skippedNow += (MemoryUtil.memGetInt(p) - count) / 6;
                MemoryUtil.memPutInt(p, count);
                MemoryUtil.memPutInt(p + 8, first);
                solidPatched = true;
                patched++;
                continue;
            }
            for (int pass = 0; pass < 1; pass++) {
                int li = l + 1;
                if (posCount[li][i] != 1) {
                    return false;
                }
                long p = cmds + (long) CMD * (listBase[li] + posFirst[li][i]);
                if (pass == 0) {
                    skippedNow += (MemoryUtil.memGetInt(p) - count) / 6; // statistics: quads left out per frame
                }
                MemoryUtil.memPutInt(p, count);
                MemoryUtil.memPutInt(p + 8, first);
            }
            patched++;
        }
        return true;
    }

    /** Bins (bit per bin, bin 0 always) of a section layer that can face the eye (see visibleBins' margin). */
    private static int visibleBins(SectionData d, int l, int x, int y, int z, double ex, double ey, double ez) {
        int vis = FaceBins.visible(d.planes[l], x, y, z, ex, ey, ez, faceBands || (cardLayers & (1 << l)) != 0);
        if (l != Terrain.solidIndex || FaceBands.ENABLED) return vis;
        int present = d.binsPresent[l];
        if ((present & SolidInterior.MASK) != 0) {
            vis = SolidInterior.visible(vis, interior, ex - x, ey - y, ez - z);
        }
        return (present & SolidInterior.SLICES) == 0 ? vis
                : SolidInterior.slices(vis, interior, ex - x, ey - y, ez - z, FaceBins.margin(x, y, z, ex, ey, ez));
    }

    /** Index list of the quads in {@code mask}'s bins, vanilla's order, into the page's index arena. */
    static void buildSkipList(SectionData d, int l, int mask, byte[] qb, int quads) {
        Pages.Page pg = d.page[l];
        Arena ia = pg.indices;
        if (d.skipMask[l] >= 0) {
            pg.freeSkip(d.skipStart[l], d.skipCap[l]);
            d.skipMask[l] = -1;
        }
        // Compare only lists actually rebuilt, before GPU occlusion. An empty legacy
        // selection used to draw the entire layer through the sequential index prefix.
        if ((cardLayers & (1 << l)) != 0 && (d.binsPresent[l] & ~mask & 0x780) != 0) cardLists++;
        if (interior && l == Terrain.solidIndex && (d.binsPresent[l] & SolidInterior.MASK) != 0
                && (mask & SolidInterior.MASK) == 0) interiorLists++;
        int extra = 0;
        if (FaceBands.ENABLED && faceBands && qb != null && d.planes[l].length == FaceBands.BINS
                && ee.vance.antimatter.probe.Watch.on()) {
            int coarse = FaceBands.coarse(mask) & d.binsPresent[l];
            extra = (coarse == 0 ? d.binsPresent[l] : coarse) & ~mask;
            bandLists++;
        }
        int n;
        if (ia.unit == 2) {
            // Three words per source quad suffice even when no bin is skipped. No count pass.
            ensureScratch(quads * 3);
            n = CompactIndices.write(skipScratch, quads, qb, mask);
            if (extra != 0) {
                for (int q = 0; q < quads; q++) {
                    if ((extra & (1 << qb[q])) != 0) bandExtra++;
                }
            }
        } else {
            n = writeWideList(quads, qb, mask, extra);
        }
        int start = pg.claimSkip(d.vStart[l], d.vCount[l], n);
        if (n > 0) {
            ia.upload(start, skipScratch, (long) ia.unit * n);
            if (ia.unit == 2) CompactIndices.savedBytes += n * 2L;
        }
        d.skipMask[l] = mask;
        d.skipStart[l] = start;
        d.skipCount[l] = n;
        d.skipCap[l] = n;
        skipLists++;
        skipListQuads += quads;
    }

    private static void ensureScratch(int words) {
        if (words > skipScratchCap) {
            int capacity = Math.max(words * 2, 1 << 16);
            long data = MemoryUtil.nmemRealloc(skipScratch, 4L * capacity);
            if (data == 0) throw new OutOfMemoryError("terrain face indices");
            skipScratch = data;
            skipScratchCap = capacity;
        }
    }

    private static int writeWideList(int quads, byte[] qb, int mask, int extra) {
        int kept = 0;
        for (int q = 0; q < quads; q++) {
            if (qb == null || (mask & (1 << qb[q])) != 0) {
                kept++;
            } else if (FaceBands.ENABLED && (extra & (1 << qb[q])) != 0) {
                bandExtra++;
            }
        }
        int n = kept * 6;
        ensureScratch(n);
        long p = skipScratch;
        for (int q = 0; q < quads; q++) {
            if (qb == null || (mask & (1 << qb[q])) != 0) {
                int v = 4 * q;
                MemoryUtil.memPutInt(p, v);
                MemoryUtil.memPutInt(p + 4, v + 1);
                MemoryUtil.memPutInt(p + 8, v + 2);
                MemoryUtil.memPutInt(p + 12, v + 2);
                MemoryUtil.memPutInt(p + 16, v + 3);
                MemoryUtil.memPutInt(p + 20, v);
                p += 24;
            }
        }
        return n;
    }

    /**
     * The translucent layer's sorted indices (the CPU copy of the last upload, vanilla's quad order for this camera)
     * without the quads of bins the eye is behind: the same order, fewer quads. Indices past the mesh (a resort made
     * for an older mesh) are dropped, as their triangles would be degenerate anyway.
     */
    private static boolean buildSortedSkipList(SectionData d, int l, int mask, byte[] qb, int quads) {
        Pages.Page pg = d.page[l];
        Arena ia = pg.indices;
        if (d.skipMask[l] >= 0) {
            pg.freeSkip(d.skipStart[l], d.skipCap[l]);
            d.skipMask[l] = -1;
        }
        byte[] src = d.lastIndices[l];
        int bytes = d.iBytes[l];
        int total = Math.min(d.iCount[l], d.iValid[l]);
        total = Math.min(total, src.length / Math.max(1, bytes));
        ensureScratch(total);
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(src).order(java.nio.ByteOrder.nativeOrder());
        int n = 0;
        int vertices = d.vCount[l];
        for (int t = 0; t + 5 < total; t += 6) {
            int first = bytes == 2 ? bb.getShort(2 * t) & 0xFFFF : bb.getInt(4 * t);
            int q = first >> 2;
            if (q >= quads || (mask & (1 << qb[q])) == 0) {
                continue;
            }
            boolean inside = true;
            for (int k = 0; k < 6; k++) {
                int v = bytes == 2 ? bb.getShort(2 * (t + k)) & 0xFFFF : bb.getInt(4 * (t + k));
                inside &= v < vertices && v >> 2 == q;
                MemoryUtil.memPutInt(skipScratch + 4L * (n + k), v);
            }
            if (!inside) {
                // not vanilla's six indices per quad: this layer is drawn whole from now on (nothing guessed)
                d.qbins[l] = null;
                return false;
            }
            n += 6;
        }
        int start = n > 0 ? ia.alloc(n) : 0;
        if (n > 0) {
            ia.upload(start, skipScratch, 4L * n);
        }
        d.skipMask[l] = mask;
        d.skipStart[l] = start;
        d.skipCount[l] = n;
        d.skipCap[l] = n;
        skipLists++;
        skipListQuads += quads;
        return true;
    }

    /** Commands of every list from the gathered arrays (instance counts are set by {@link #instances}). */
    private static void buildLists() {
        cmdsDirty = true;
        cmdCount = 0;
        skippedNow = 0;
        int solid = Terrain.solidIndex;
        int lists = Terrain.LAYERS + 1;
        if (posFirst.length < lists || posFirst[0].length < secs.length) {
            posFirst = new int[lists][secs.length];
            posCount = new int[lists][secs.length];
        }
        for (int li = 0; li < lists; li++) {
            int l = li == 0 ? solid : li - 1;
            listBase[li] = cmdCount;
            if (li == solid + 1) {
                preparePhase2Batches();
                byPageList[li] = byPageList[0];
                continue;
            }
            java.util.Arrays.fill(posCount[li], 0, secCount, 0);
            if (!Terrain.owned[l]) {
                batches[li].reset();
                byPageList[li] = false;
                continue;
            }
            buildList(li, l);
        }
    }

    /** Instance counts (phase 1 on from the CPU, the rest left to the GPU test) and the test's ranges, every list. */
    private static void instances(int direct) {
        cmdsDirty = true;
        maxRun = 0;
        if (tested > 0) {
            ensureRanges(tested);
            MemoryUtil.memSet(ranges, 0, (long) rangeStride * tested);
        }
        int solid = Terrain.solidIndex;
        solidPhases(direct);
        for (int li = 1; li < Terrain.LAYERS + 1; li++) {
            int l = li - 1;
            if (li == solid + 1 || !Terrain.owned[l]) {
                continue;
            }
            long base = cmds + (long) CMD * listBase[li];
            int[] pf = posFirst[li];
            int[] pc = posCount[li];
            for (int i = 0; i < secCount; i++) {
                int e = pc[i];
                if (e == 0) {
                    continue;
                }
                int first = pf[i];
                boolean on = phase1[i] && !clip.hidden(i, l);
                for (int k = 0; k < e; k++) {
                    MemoryUtil.memPutInt(base + (long) CMD * (first + k) + 4, on ? 1 : 0);
                }
                // the test switches on the solid layer's phase 2 entries and every later layer's entries
                if (!on && testIndex[i] >= 0) {
                    long r = ranges + (long) rangeStride * testIndex[i] + 8L * l;
                    MemoryUtil.memPutInt(r, listBase[li] + first);
                    MemoryUtil.memPutInt(r + 4, e);
                    maxRun = Math.max(maxRun, e);
                }
            }
        }
    }

    private static final Terrain.Draws DR = new Terrain.Draws();

    /** Per command list: built as page batches (offsets by base instance). */
    private static boolean[] byPageList = new boolean[6];

    /** This frame's lists for layer {@code l} are page batches (no region offset table needed). */
    static boolean layerByPage(int l) {
        int li = l + 1;
        return builtFrame == Terrain.frame() && li < byPageList.length && byPageList[li]
                && (l != Terrain.solidIndex || byPageList[0]);
    }

    /** Entry index to its section's index (the command's base instance). */
    private static int[] entrySec = new int[4096];
    /** Per list and section: first command and run length. Row 0 always describes the unsplit solid template. */
    private static int[][] posFirst = new int[6][1024];
    private static int[][] posCount = new int[6][1024];

    /** Whether layer {@code l} draws page batches (every region in one multi-draw, offsets by base instance). */
    static boolean pageBatches(int l) {
        if (!ee.vance.antimatter.core.Feature.TERRAIN_PAGE_DRAWS.on()) {
            return false;
        }
        TerrainShaders.Variant v = TerrainShaders.current(l);
        return v != null && v.inst != null;
    }

    private static void buildList(int li, int l) {
        boolean ordered = !Terrain.orderFree[l];
        boolean byPage = pageBatches(l);
        byPageList[li] = byPage;
        boolean reverse = Terrain.reverse[l];
        int n = secCount;
        int bit = 1 << l;
        Terrain.Draws dr = DR;
        dr.reset();
        Terrain.Batches b = batches[li] == null ? (batches[li] = new Terrain.Batches()) : batches[li];
        b.reset();
        long mark = Terrain.nextStamp();
        // cached entries: not while blended draws merge by screen rectangles (they read the section's place each time)
        for (int k = 0; k < n; k++) {
            int i = reverse ? n - 1 - k : k;
            if ((layerMask[i] & bit) == 0) {
                continue;
            }
            int at = dr.size;
            int e = 1;
            Pages.Page pg;
            Region region;
            int kind;
            // vanilla's own steps for this entry (as before the cache), then the entry as it came out is kept
            SectionData d = secs[i];
            RenderSection s = secObj[i];
            region = d.region;
            pg = d.page[l];
            kind = d.iStart[l] >= 0 ? 1 : 0;
            if (faceSkip && ordered && d.iStart[l] >= 0 && d.drawMask[l] != 0) {
                // translucent: the sorted order without the quads facing away
                dr.curTex = d.region.base + d.slot;
                dr.add(d.skipCount[l], (long) d.skipStart[l] * 4, d.vStart[l]);
                skippedNow += (Math.min(d.iCount[l], d.iValid[l]) - d.skipCount[l]) / 6;
                e = 1;
            } else if (faceSkip && !ordered && pg.prefixQuads > 0 && d.iStart[l] < 0) {
                // terrain.faceSkip: through the page's index arena, the full mesh (sequential prefix) or the skip list
                kind |= 1;
                int dm = d.drawMask[l];
                dr.curTex = d.region.base + d.slot;
                if (dm == 0) {
                    dr.add(d.iCount[l], 0L, d.vStart[l]);
                } else {
                    dr.add(d.skipCount[l], (long) d.skipStart[l] * 4, d.vStart[l]);
                    skippedNow += d.vCount[l] / 4 - d.skipCount[l] / 6;
                }
                e = 1;
            } else {
                e = Terrain.emit(d, l, dr, s.getOrigin());
            }
            entriesRead++;
            Region.Layer rl = region.layers[l];
            if (e == 0) {
                continue;
            }
            if (entrySec.length < dr.size) {
                entrySec = java.util.Arrays.copyOf(entrySec, dr.size * 2);
            }
            for (int k2 = at; k2 < dr.size; k2++) {
                entrySec[k2] = i;
            }
            int batch;
            if (byPage) {
                // offsets by base instance: one batch per page and kind for every region (blended layers: consecutive
                // entries of one page, vanilla's order)
                if (ordered) {
                    batch = b.placeOrdered(pg, null, kind, 0, at,
                            ee.vance.antimatter.core.Feature.TERRAIN_MERGE_BLENDED.on() ? ScreenRect.of(secs[i], l, secObj[i].getOrigin()) : null);
                } else {
                    if (pg.mark != mark) {
                        pg.mark = mark;
                        java.util.Arrays.fill(pg.count, -1);
                    }
                    batch = pg.count[kind];
                    if (batch < 0 || batch >= b.size || b.page[batch] != pg || b.region[batch] != null || b.kind[batch] != kind) {
                        batch = b.add(pg, null, kind, at);
                        pg.count[kind] = batch;
                    }
                }
            } else if (ordered) {
                batch = b.placeOrdered(pg, region, kind, 0, at,
                        ee.vance.antimatter.core.Feature.TERRAIN_MERGE_BLENDED.on() ? ScreenRect.of(secs[i], l, secObj[i].getOrigin()) : null);
            } else {
                if (rl.mark != mark) {
                    rl.mark = mark;
                    java.util.Arrays.fill(rl.count, -1);
                }
                batch = rl.count[kind];
                if (batch < 0 || batch >= b.size || b.page[batch] != pg || b.region[batch] != region || b.kind[batch] != kind) {
                    batch = b.add(pg, region, kind, at);
                    rl.count[kind] = batch;
                }
            }
            b.n[batch] += e;
            for (int q = 0; q < e; q++) {
                dr.batch(at + q, batch);
            }
        }
        if (fillScratch.length < b.size) {
            fillScratch = new int[b.size * 2];
        }
        int pos = 0;
        for (int i = 0; i < b.size; i++) {
            b.start[i] = fillScratch[i] = pos;
            pos += b.n[i];
        }
        if (li == 0 && solidSec.length < dr.size) {
            solidSec = new int[dr.size * 2];
        }
        ensureCmds(cmdCount + dr.size);
        long base = cmds + (long) CMD * cmdCount;
        writeCommands(base, dr, byPage, entrySec, fillScratch, posFirst[li], posCount[li], li == 0 ? solidSec : null);
        if (li == 0) {
            solidEntries = dr.size;
            keepSolidTemplate(base, b);
        }
        cmdCount += dr.size;
    }

    /**
     * Each section emits one consecutive run in one batch. Place entries in encounter order within their
     * batch, recording both directions of the solid template lookup while the final positions are in hand.
     * Draws represents offsets as firstIndex * 4 throughout this builder, including the short face
     * lists. Indirect commands always hold element numbers. Only submission selects the index type.
     * The caller starts next at the batch offsets and clears count for all gathered sections.
     */
    static void writeCommands(long base, Terrain.Draws dr, boolean byPage, int[] sections, int[] next,
                              int[] first, int[] count, int[] templateSections) {
        for (int i = 0; i < dr.size; i++) {
            int pos = next[dr.batchOf(i)]++;
            int section = sections[i];
            if (count[section]++ == 0) {
                first[section] = pos;
            }
            if (templateSections != null) {
                templateSections[pos] = section;
            }
            long p = base + (long) CMD * pos;
            MemoryUtil.memPutInt(p, dr.count(i));
            MemoryUtil.memPutInt(p + 4, 0);
            MemoryUtil.memPutInt(p + 8, (int) (dr.offset(i) >> 2));
            MemoryUtil.memPutInt(p + 12, dr.base(i));
            MemoryUtil.memPutInt(p + 16, byPage ? section : 0);
        }
    }

    // The solid layer's full list (vanilla's order) kept on the side: each test pass writes phase 1 (sections drawn
    // without the test) and phase 2 (sections the test may switch on) from it, so neither list carries commands that
    // can never draw (the old phase 2 was a full copy with every phase 1 section in it at instance count 0).
    private static long solidTpl;
    private static int solidTplCap;
    private static int[] solidSec = new int[4096];
    private static int[] tplStart = new int[64];
    private static int[] tplN = new int[64];
    private static int tplBatches;
    private static boolean solidPatched;

    /** Any guard failure restores encounter order before this frame's commands reach the GPU. */
    private static boolean depthOrder(double cx, double cy, double cz, boolean rebuild) {
        try {
            if (Feature.TERRAIN_EARLY_DEPTH.on()) {
                if (earlyDepth == null) earlyDepth = new EarlyDepth();
                if (!earlyDepth.eligible()) return earlyDepth.clear();
                return earlyDepth.update(ScreenRect.matrix(), cx, cy, cz, rebuild, solidEntries,
                        tplBatches, tplStart, tplN, solidSec, posCount[0], ox, oy, oz, uHas, uB);
            }
        } catch (Throwable t) {
            Guard.fail(Feature.TERRAIN_EARLY_DEPTH, t);
        }
        boolean changed = earlyDepth != null && earlyDepth.order != null;
        earlyDepth = null;
        return changed;
    }

    private static void keepSolidTemplate(long base, Terrain.Batches b) {
        int n = solidEntries;
        if (solidTplCap < n) {
            solidTplCap = Math.max(n * 2, 4096);
            solidTpl = MemoryUtil.nmemRealloc(solidTpl, (long) CMD * solidTplCap);
        }
        MemoryUtil.memCopy(base, solidTpl, (long) CMD * n);
        if (tplStart.length < b.size) {
            tplStart = new int[b.size * 2];
            tplN = new int[b.size * 2];
        }
        for (int k = 0; k < b.size; k++) {
            tplStart[k] = b.start[k];
            tplN[k] = b.n[k];
        }
        tplBatches = b.size;
    }

    /**
     * Both phases share the original solid span. Each template run is direct, tested or fogged, never
     * both direct and tested. Keep each phase in batch order and place phase 2 just after phase 1.
     */
    private static void solidPhases(int direct) {
        int solid = Terrain.solidIndex;
        int li2 = solid + 1;
        if (direct < 0 || direct > solidEntries) throw new IllegalStateException("Invalid solid draw count");
        listBase[li2] = listBase[0] + direct;
        Terrain.Batches b0 = batches[0];
        Terrain.Batches b2 = batches[li2];
        long base0 = cmds + (long) CMD * listBase[0];
        long base2 = cmds + (long) CMD * listBase[li2];
        int[] first = posFirst[0];
        int[] count = posCount[0];
        int[] order = earlyDepth == null ? null : earlyDepth.order;
        int o0 = 0;
        int o2 = 0;
        for (int k = 0; k < tplBatches && k < b0.size && k < b2.size; k++) {
            b0.start[k] = o0;
            b2.start[k] = o2;
            int end = tplStart[k] + tplN[k];
            for (int at = tplStart[k]; at < end; at++) {
                int pos = order == null ? at : order[at];
                int i = solidSec[pos];
                long src = solidTpl + (long) CMD * pos;
                if (phase1[i]) {
                    // Flight clipping runs only with the box test off. The
                    // CPU owns this list and rebuilds it on clip changes.
                    // Keep the template for patches and shorten just the
                    // submitted runs, preserving every base instance.
                    if (clip.hidden(i, solid)) {
                        solidOmitted++;
                        continue;
                    }
                    if (o0 >= direct) throw new IllegalStateException("Overlapping solid phases");
                    long dst = base0 + (long) CMD * o0;
                    MemoryUtil.memCopy(src, dst, CMD);
                    if (order != null && earlyDepth.outside[pos]) MemoryUtil.memPutInt(dst, 0);
                    MemoryUtil.memPutInt(dst + 4, 1);
                    o0++;
                } else if (testIndex[i] >= 0) {
                    if (o2 >= solidEntries - direct) throw new IllegalStateException("Solid phase exceeds template");
                    long dst = base2 + (long) CMD * o2;
                    MemoryUtil.memCopy(src, dst, CMD);
                    // The box test may still enable this command for another layer. Leave it empty.
                    if (order != null && earlyDepth.outside[pos]) MemoryUtil.memPutInt(dst, 0);
                    MemoryUtil.memPutInt(dst + 4, 0);
                    // The whole section takes the same phase. Its template run remains contiguous here.
                    if (first[i] == pos) {
                        long r = ranges + (long) rangeStride * testIndex[i] + 8L * solid;
                        MemoryUtil.memPutInt(r, listBase[li2] + o2);
                        MemoryUtil.memPutInt(r + 4, count[i]);
                        maxRun = Math.max(maxRun, count[i]);
                    }
                    o2++;
                }
            }
            b0.n[k] = o0 - b0.start[k];
            b2.n[k] = o2 - b2.start[k];
        }
        solidPatched = false;
    }

    private static int[] fillScratch = new int[256];
    private static int solidEntries;
    private static long solidOmitted;

    /** Phase 2 uses the same batch bindings. Its starts and sizes are filled by solidPhases. */
    private static void preparePhase2Batches() {
        int li = Terrain.solidIndex + 1;
        Terrain.Batches src = batches[0];
        Terrain.Batches b = batches[li] == null ? (batches[li] = new Terrain.Batches()) : batches[li];
        b.reset();
        for (int i = 0; i < src.size; i++) {
            b.add(src.page[i], src.region[i], src.kind[i], 0);
        }
    }

    private static long cmdBufBytes = -1;
    private static long visBytes;
    /** The CPU command array changed since the GPU's copy was last filled from it. */
    private static boolean cmdsDirty = true;

    // ---------------------------------------------------------------- commands the GPU reads
    //
    // The CPU writes every byte the indirect draws read; nothing on the GPU copies into the command buffer. Mesa iris
    // on a Meteor Lake iGPU (i915 with GuC, Mesa 26.1.2) hung the GPU (20 s freezes, context resets) when the indirect
    // draws read a buffer that glCopyBufferSubData had filled earlier in the same frame: the command streamer read the
    // commands before the copy's writes were visible to it, from storage just respecified, so garbage counts. A
    // glFinish right after that copy made the hang go away, a glFinish right before it did not.
    //
    // GL 4.4 (buffer storage): a ring of persistently mapped buffers; a slot is written only after the fence placed
    // behind the last draws that read it has passed (never waits: no free slot means the driver path below). Else, and
    // as that fallback: glBufferData with the data (a fresh store the driver fills from client memory). A slot is
    // filled again only when the commands changed or the box test wrote instance counts into it.
    // DeviceTerrain can keep the same validated slot and reset only the instance switches in place.
    /** Frame-sync tokens retire a slot after the frame's swap fence, up to a frame later than a mid-frame fence: more slots. */
    private static final int SLOTS = 8;
    private static final int[] slotBuf = new int[SLOTS];
    private static final long[] slotMap = new long[SLOTS];
    private static final long[] slotCap = new long[SLOTS];
    private static final long[] slotFence = new long[SLOTS];
    private static final long[] copyEnd = new long[SLOTS];
    /** The slot cmdBuf is, or -1 for the stream buffer. */
    private static int slot = -1;
    private static boolean slotsOk;
    private static int streamBuf;
    /** The box test wrote instance counts into cmdBuf since it was filled. */
    private static boolean cmdTested;
    /** The next box pass must reset its candidate switches before testing fresh depth. */
    private static boolean resetPending;
    static long cmdFills;
    static long cmdStreamFills;

    private static void upload(boolean cam, boolean offsets, boolean boxesChanged) {
        resetPending = false;
        if (offsets) {
            Terrain.SecOffsets.upload(secCount);
        }
        long bytes = (long) CMD * Math.max(1, cmdCount);
        if (Arena.epoch != checkedEpoch) {
            cmdsDirty = true; // a buffer the commands point into changed size: checked again before the GPU sees them
        }
        if (cmdsDirty || cmdBufBytes != bytes) {
            if (cmdCount == 0) {
                ensureCmds(1);
                MemoryUtil.memSet(cmds, 0, CMD); // the one command the buffer then holds draws nothing
            }
            checkCommands();
            checkedEpoch = Arena.epoch;
            fillCommands(bytes);
            cmdsDirty = false;
        } else if (cmdTested || cmdBuf == 0) {
            if (DeviceTerrain.ENABLED && cmdTested && !cam && !boxesChanged && testing && slot >= 0
                    && cmdBuf != 0 && cmdBuf == slotBuf[slot] && slotFence[slot] == 0
                    && DeviceTerrain.fits(tested, candidates, Terrain.LAYERS, rangeStride, maxRun,
                            bytes, slotCap[slot], visBytes) && DeviceTerrain.ready()) {
                // Same commands, same tests, same range table. Keep last frame's visibility until
                // test() clears the affected switches. Phase 1 cannot read any of those commands.
                resetPending = true;
                return;
            }
            fillCommands(bytes); // last frame's box test switched commands on in this copy
        }
        if (boxesChanged) {
            TerrainGl.bufData(boxBuf, 32L * Math.max(1, secCount), secBoxes, TerrainGl.STREAM);
        }
        // test() returns before binding any of these buffers when no section is tested.
        // Keep box uploads above this guard: a later turn may use the same anchor.
        if (tested == 0) {
            return;
        }
        if (cam) {
            TerrainGl.bufData(testBuf, 4L * tested, testList, TerrainGl.STREAM);
            TerrainGl.bufData(rangeBuf, (long) rangeStride * tested, ranges, TerrainGl.STREAM);
        }
        if (visBytes < 4L * tested) {
            visBytes = Math.max(4L * tested * 2, 16384);
            TerrainGl.bufData(visBuf, visBytes, 0, TerrainGl.STREAM);
        }
        TerrainGl.bufClearU32(visBuf);
    }

    /** Puts the CPU command array ({@code bytes} of it) where the next draws read it: a free ring slot, else a fresh store. */
    private static void fillCommands(long bytes) {
        if (slot >= 0 && slotFence[slot] == 0) {
            slotFence[slot] = TerrainGl.frameFence(); // behind every draw that read the slot so far
            if (slotFence[slot] != 0) copyEnd[slot] = Staging.coveredByDraw();
        }
        cmdTested = false;
        cmdBufBytes = bytes;
        cmdFills++;
        if (slotsOk) {
            for (int k = 1; k <= SLOTS; k++) {
                int s = Math.floorMod(slot + k, SLOTS);
                if (slotFence[s] != 0) {
                    if (!TerrainGl.fenceDone(slotFence[s])) {
                        continue; // the GPU may still read it
                    }
                    if (copyEnd[s] != 0) {
                        Staging.drawFinished(copyEnd[s]);
                        copyEnd[s] = 0;
                    }
                    TerrainGl.fenceDelete(slotFence[s]);
                    slotFence[s] = 0;
                }
                if (slotCap[s] < bytes) {
                    TerrainGl.bufDelete(slotBuf[s]);
                    long cap = Math.max(bytes + bytes / 2, 65536);
                    slotBuf[s] = TerrainGl.bufCreate();
                    slotMap[s] = TerrainGl.bufMapPersistent(slotBuf[s], cap);
                    slotCap[s] = slotMap[s] == 0 ? 0 : cap;
                    if (slotMap[s] == 0) {
                        slotsOk = false;
                        Log.info("Terrain: command ring not mappable, commands go through glBufferData");
                        break;
                    }
                }
                MemoryUtil.memCopy(cmds, slotMap[s], bytes);
                slot = s;
                cmdBuf = slotBuf[s];
                return;
            }
        }
        // no free slot (the GPU is behind) or no buffer storage: a fresh store the driver fills from client memory
        TerrainGl.bufData(streamBuf, bytes, cmds, TerrainGl.STREAM);
        cmdStreamFills++;
        slot = -1;
        cmdBuf = streamBuf;
    }

    static String commandLine() {
        return "indirect commands filled by the CPU " + cmdFills + " times (" + cmdStreamFills + " through glBufferData), "
                + (DeviceTerrain.ENABLED ? DeviceTerrain.passes + " device resets saving " + DeviceTerrain.savedBytes + " upload bytes, " : "")
                + readsSkipped + " duplicate hint reads skipped (hidden count estimated), " + refreshBoxesSkipped + " refresh boxes saved"
                + (FaceBands.ENABLED ? ", face bands removed " + bandExtra + " extra quads across " + bandLists
                        + " watched list builds" : "")
                + clip.report() + ", " + solidOmitted + " silent solids omitted, " + cardLists + " lists trimmed plant faces"
                + ", " + interiorLists + " solid lists excluding interiors"
                + (earlyDepth == null ? "" : ", " + earlyDepth.report());
    }

    private static int checkedEpoch = -1;

    /**
     * Every list's batches read commands inside the array, and every command stays inside the buffers its batch binds
     * (GpuSafety). Runs before the commands are filled for the GPU (commands or lists changed) and when any arena changed size.
     */
    private static void checkCommands() {
        for (int li = 0; li < listBase.length && li < batches.length; li++) {
            Terrain.Batches b = batches[li];
            if (b == null) {
                continue;
            }
            for (int i = 0; i < b.size; i++) {
                if (b.n[i] <= 0) {
                    continue;
                }
                long from = (long) listBase[li] + b.start[i];
                if (b.start[i] < 0 || from < 0 || from + b.n[i] > cmdCount) {
                    GpuSafety.badReads++;
                    GpuSafety.report(String.format(java.util.Locale.ROOT, "list %d batch %d reads commands %d to %d of %d", li, i, from,
                            from + b.n[i], cmdCount));
                    b.n[i] = from < 0 || from >= cmdCount ? 0 : (int) (cmdCount - from);
                    if (b.n[i] == 0) {
                        continue;
                    }
                }
                if (b.page[i] == null) {
                    b.n[i] = 0;
                    continue;
                }
                GpuSafety.commands(cmds, (int) from, b.n[i], cmdCount, b.page[i], (b.kind[i] & 1) == 1, secCount, "list " + li);
            }
        }
    }

    // ---------------------------------------------------------------- draw

    /** Solid layer: phase 1, the box test, phase 2. The variant shader is applied when this is called. */
    static void drawSolid(TerrainShaders.Variant v, int format, Matrix4f proj, Matrix4f view) {
        if (holdCommands) {
            holdCommands = false;
            upload(false, false, false);
        }
        PackDepth.begin(v != null && v.bare != null);
        twice(0, v, format);
        if (testing) {
            test(v, proj, view);
            twice(Terrain.solidIndex + 1, v, format);
        }
    }

    /** Depth first, then the colours where that depth is met, or both in one go (see {@link PackDepth}). */
    private static void twice(int li, TerrainShaders.Variant v, int format) {
        Terrain.Batches b = batches[li];
        boolean two = v != null && v.bare != null && PackDepth.on() && b != null && b.size > 0;
        for (int i = 0; two && i < b.size; i++) two = b.region[i] == null; // everything offset by base instance
        if (!two) {
            drawList(li, v, format);
            return;
        }
        PackDepth.depth();
        try {
            silent = v.bare;
            drawList(li, v, format);
            silent = null;
            PackDepth.colour();
            drawList(li, v, format);
        } finally {
            silent = null;
            PackDepth.done();
        }
    }

    private static TerrainShaders.Variant silent;

    static void drawLayer(int l, TerrainShaders.Variant v, int format) {
        twice(l + 1, v, format);
        if (Terrain.typeOf(l) == net.minecraft.client.renderer.RenderType.cutout()) PackDepth.end();
    }

    /** The last drawList issued at least one draw call (false: the layer put no fragment on screen). */
    static boolean listDrew;

    private static void drawList(int li, TerrainShaders.Variant v, int format) {
        listDrew = false;
        Terrain.Batches b = batches[li];
        if (b == null || b.size == 0) {
            return;
        }
        DistantSurface.interrupt();
        int quadId = Terrain.QuadIndex.id();
        long base = (long) CMD * listBase[li];
        {
            for (int i = 0; i < b.size; i++) {
                int kind = b.kind[i];
                TerrainShaders.Variant var = Terrain.variant(v, kind);
                if (var == null) {
                    continue;
                }
                if (b.region[i] == null) {
                    var = silent != null ? silent : var.inst; // a page batch: offsets by base instance
                    if (var == null) {
                        continue;
                    }
                    Terrain.use(var);
                } else {
                    Terrain.use(var);
                    Terrain.bindRegion(var, b.region[i]);
                }
                if (b.n[i] == 0) {
                    continue;
                }
                long at = base + (long) CMD * b.start[i];
                if (b.start[i] < 0 || at + (long) CMD * b.n[i] > cmdBufBytes) {
                    // never read a command past the buffer (an indirect read is not bounds-checked on every GPU)
                    GpuSafety.badReads++;
                    GpuSafety.report(String.format(java.util.Locale.ROOT, "list %d batch %d reads command bytes %d to %d of %d", li, i, at,
                            at + (long) CMD * b.n[i], cmdBufBytes));
                    continue;
                }
                boolean indexed = (kind & 1) == 1;
                listDrew = true;
                b.page[i].bind(indexed, format, quadId, Terrain.SecOffsets.id());
                int issued = 1;
                if (li == 0 && Feature.DIRECT_SOLIDS.on() && !testing && byPageList[0] && interior
                        && !cmdsDirty && checkedEpoch == Arena.epoch && TerrainGl.caps().OpenGL42
                        && at + (long) CMD * b.n[i] <= (long) CMD * cmdCount) {
                    issued = TerrainGl.drawChecked(cmds + at, b.n[i], b.page[i].indirectType(indexed));
                } else {
                    TerrainGl.multiDrawIndirect(cmdBuf, at, b.n[i], b.page[i].indirectType(indexed));
                }
                Terrain.STATS.frameDraws += issued;
                Terrain.STATS.layerDraws[li == 0 ? Terrain.solidIndex : li - 1] += issued;
            }
        }
        TerrainGl.indirectDone();
    }

    /**
     * The box pass has two consumers. Indirect commands need fresh depth results on every frame.
     * Phase 1 predictions can share a sample between identical views, even if a mod changes the depth
     * behind our back. A wrong prediction either draws a hidden section or tests one before drawing it.
     */
    static final class Feedback {
        private final Matrix4f projection = new Matrix4f();
        private final Matrix4f modelView = new Matrix4f();
        private long lastFrame = -1;
        private long sample = -1;

        boolean needed(long frame, boolean changed, boolean measuring, Matrix4f proj, Matrix4f view) {
            boolean consecutive = lastFrame >= 0 && frame == lastFrame + 1;
            lastFrame = frame;
            if (consecutive && !changed && !measuring && frame - sample < 8
                    && projection.equals(proj) && modelView.equals(view)) {
                return false;
            }
            sample = frame;
            projection.set(proj);
            modelView.set(view);
            return true;
        }
    }

    private static void test(TerrainShaders.Variant v, Matrix4f proj, Matrix4f view) {
        if (tested == 0) {
            return;
        }
        long frame = Terrain.frame();
        boolean feedback = FEEDBACK.needed(frame, feedbackDirty, OcclusionGate.measuring(), proj, view);
        if (!feedback) {
            skippedRead[(int) (frame % READ_AGE)] = frame;
            readsSkipped++;
            refreshBoxesSkipped += tested - candidates;
        }
        int boxes = feedback ? tested : candidates;
        if (boxes == 0) {
            return;
        }
        boolean depthMask = TerrainGl.depthWriteMask();
        boolean cull = TerrainGl.cullEnabled();
        Terrain.clearApplied(); // program 0 and its textures off, so ShaderInstance's own bookkeeping stays right
        RenderSystem.depthMask(false);
        RenderSystem.colorMask(false, false, false, false);
        // front faces only: the eye is outside every tested box (near boxes are never tested), so every pixel a back
        // face covers is covered by a front face that lies nearer and passes wherever the back face would
        boolean frontOnly = TerrainGl.cullModeBackCcw();
        if (frontOnly) {
            RenderSystem.enableCull();
        } else {
            RenderSystem.disableCull(); // unusual winding state: both faces, as before
        }
        TerrainGl.storage(1, visBuf);
        TerrainGl.storage(2, rangeBuf);
        TerrainGl.storage(3, cmdBuf);
        if (DeviceTerrain.ENABLED && resetPending) {
            resetPending = false;
            if (!DeviceTerrain.reset(testBuf, tested, cmdBufBytes)) {
                // Even a failed first dispatch falls back on this frame. Retire the old slot behind
                // the phase 1 reads and any attempted writes before binding a fresh CPU copy.
                TerrainGl.barrierAfterBoxTest();
                fillCommands(cmdBufBytes);
                TerrainGl.storage(3, cmdBuf);
                TerrainGl.bufClearU32(visBuf);
            }
        }
        ProgramManager.glUseProgram(program);
        TerrainGl.viewBlock(viewBuf, VIEW_BINDING, proj, view, delta, maxRun);
        TerrainGl.storage(0, boxBuf);
        TerrainGl.storage(4, testBuf);
        TerrainGl.vaoBind(vao);
        TerrainGl.drawBoxes(boxes);
        cmdTested = candidates != 0; // refresh boxes have empty ranges in every layer
        TerrainGl.vaoBind(0);
        TerrainGl.barrierAfterBoxTest();
        for (int i = 0; i < 5; i++) {
            TerrainGl.storage(i, 0);
        }
        TerrainGl.unbindBlock(VIEW_BINDING);
        ProgramManager.glUseProgram(0);
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.depthMask(depthMask);
        if (cull) {
            RenderSystem.enableCull();
        } else {
            RenderSystem.disableCull();
        }
        Terrain.forgetApplied(); // phase 2 applies its own variant (page batches: the base instance one)
        if (!feedback) {
            return;
        }
        // read the result back later, without waiting
        int r = ring++ % RING;
        TerrainGl.fenceDelete(fence[r]);
        fence[r] = 0;
        long need = 4L * tested;
        if (TerrainGl.bufferStorage()) {
            if (readCap[r] < need || readMap[r] == 0) {
                TerrainGl.bufDelete(readBuf[r]);
                readBuf[r] = TerrainGl.bufCreate();
                long cap = Math.max(need * 2, 16384);
                readMap[r] = TerrainGl.bufMapPersistentRead(readBuf[r], cap);
                readCap[r] = readMap[r] == 0 ? 0 : cap;
            }
        } else {
            readMap[r] = 0;
        }
        if (readMap[r] == 0) {
            TerrainGl.bufData(readBuf[r], need, 0, TerrainGl.STREAM_READ);
        }
        TerrainGl.bufCopy(visBuf, 0, readBuf[r], 0, need);
        readFrame[r] = Terrain.frame();
        readPending[r] = true;
        if (readMap[r] == 0) {
            fence[r] = TerrainGl.fence(); // read through the driver: only once the copy is done
        }
        SectionData[] keep = readSecs[r];
        if (keep == null || keep.length < tested) {
            keep = readSecs[r] = new SectionData[Math.max(tested, 256) * 2];
        }
        // the test list holds each test's section (testIndex inverted): only the tested sections are visited
        for (int t = 0; t < tested; t++) {
            keep[t] = secs[MemoryUtil.memGetInt(testList + 4L * t)];
        }
        readCount[r] = tested;
    }

    /** Collects finished readbacks: sets each tested section's hint for the next frames. Never waits. */
    private static void collect() {
        // Keep the last sampled hidden count for gaps on the same delayed timeline as mapped results.
        // This estimate is for display only. The cost gate always takes full samples.
        long frame = Terrain.frame();
        if (frame > READ_AGE && skippedRead[(int) (frame % READ_AGE)] == frame - READ_AGE && !OcclusionGate.measuring()) {
            Terrain.STATS.frameCulled += lastHidden;
        }
        for (int k = 0; k < RING; k++) {
            int r = (ring + k) % RING; // oldest first
            if (!readPending[r]) {
                continue;
            }
            if (readMap[r] != 0) {
                if (Terrain.frame() - readFrame[r] < READ_AGE) {
                    continue;
                }
            } else {
                if (fence[r] == 0 || !TerrainGl.fenceDone(fence[r])) {
                    continue;
                }
                TerrainGl.fenceDelete(fence[r]);
                fence[r] = 0;
            }
            readPending[r] = false;
            int n = readCount[r];
            long mapped = readMap[r];
            ByteBuffer buf = mapped != 0 ? null : MemoryUtil.memAlloc(Math.max(4, 4 * n));
            try {
                if (buf != null) {
                    TerrainGl.bufRead(readBuf[r], buf);
                }
                long hidden = 0;
                for (int i = 0; i < n; i++) {
                    SectionData d = readSecs[r][i];
                    readSecs[r][i] = null;
                    boolean vis = (buf != null ? buf.getInt(4 * i) : MemoryUtil.memGetInt(mapped + 4L * i)) != 0;
                    if (!vis) {
                        hidden++;
                    }
                    if (d != null && d.region != null) {
                        if (d.visibleHint != vis) {
                            hintsChanged = true;
                        }
                        d.visibleHint = vis;
                    }
                }
                lastHidden = hidden;
                Terrain.STATS.frameCulled += hidden;
            } finally {
                if (buf != null) {
                    MemoryUtil.memFree(buf);
                }
            }
        }
    }

    // ---------------------------------------------------------------- setup

    /** The first lines of a shader that uses storage buffers, binding qualifiers and early fragment tests. */
    private static String storageHeader() {
        if (org.lwjgl.opengl.GL.getCapabilities().OpenGL43) {
            return "#version 430 core\n";
        }
        return "#version 330 core\n#extension GL_ARB_shader_storage_buffer_object : require\n"
                + "#extension GL_ARB_shading_language_420pack : require\n#extension GL_ARB_shader_image_load_store : require\n";
    }

    private static final String VSH = """
            layout(std430, binding = 0) readonly buffer Boxes { vec4 box[]; };
            layout(std430, binding = 4) readonly buffer Tested { int testSec[]; };
            layout(std140, binding = 0) uniform AmBoxView { mat4 ProjMat; mat4 ModelViewMat; vec4 Delta; };
            flat out int inst;
            const int CORNER[36] = int[36](0,2,1, 1,2,3, 4,5,6, 5,7,6, 0,1,4, 1,5,4, 2,6,3, 3,6,7, 0,4,2, 2,4,6, 1,3,5, 3,7,5);
            void main() {
                int c = CORNER[gl_VertexID];
                inst = gl_InstanceID;
                // every storage read inside its buffer: an index past the end makes a box behind the far plane
                int s = gl_InstanceID < testSec.length() ? testSec[gl_InstanceID] : -1;
                if (s < 0 || s * 2 + 1 >= box.length()) {
                    gl_Position = vec4(0.0, 0.0, 2.0, 1.0);
                    return;
                }
                vec3 lo = box[s * 2].xyz + Delta.xyz;
                vec3 hi = box[s * 2 + 1].xyz + Delta.xyz;
                vec3 p = vec3((c & 1) != 0 ? hi.x : lo.x, (c & 2) != 0 ? hi.y : lo.y, (c & 4) != 0 ? hi.z : lo.z);
                gl_Position = ProjMat * ModelViewMat * vec4(p, 1.0);
            }
            """;
    private static final String FSH = """
            #define LAYERS_HERE
            layout(early_fragment_tests) in;
            flat in int inst;
            layout(std430, binding = 1) buffer Vis { uint vis[]; };
            layout(std430, binding = 2) readonly buffer Ranges { ivec2 ranges[]; };
            layout(std430, binding = 3) buffer Cmds { uint cmds[]; };
            layout(std140, binding = 0) uniform AmBoxView { mat4 ProjMat; mat4 ModelViewMat; vec4 Delta; };
            void main() {
                // one fragment per box switches its commands on (the others stop at the exchange); every index is
                // checked against its buffer and every loop ends at the longest run the CPU wrote (Delta.w)
                if (inst < 0 || inst >= vis.length() || vis[inst] != 0u || atomicExchange(vis[inst], 1u) != 0u) {
                    return;
                }
                int maxRun = int(Delta.w);
                int words = cmds.length();
                for (int l = 0; l < LAYERS; l++) {
                    int ri = inst * LAYERS + l;
                    if (ri >= ranges.length()) {
                        break;
                    }
                    ivec2 r = ranges[ri];
                    int e = min(r.y, maxRun);
                    for (int k = 0; k < e; k++) {
                        int w = (r.x + k) * 5 + 1;
                        if (r.x + k < 0 || w >= words) {
                            break;
                        }
                        cmds[w] = 1u;
                    }
                }
            }
            """;

    private static boolean init() {
        try {
            int n = Terrain.LAYERS;
            String head = storageHeader();
            program = TerrainGl.program(head + VSH, head + FSH.replace("#define LAYERS_HERE", "#define LAYERS " + n));
            programLayers = n;
            rangeStride = 8 * n;
            listBase = new int[n + 1];
            byPageList = new boolean[n + 1];
            batches = new Terrain.Batches[n + 1];
            rangeCap = 0;
            vao = TerrainGl.vaoCreate();
            streamBuf = TerrainGl.bufCreate();
            cmdBuf = 0;
            slot = -1;
            slotsOk = TerrainGl.bufferStorage();
            boxBuf = TerrainGl.bufCreate();
            rangeBuf = TerrainGl.bufCreate();
            visBuf = TerrainGl.bufCreate();
            testBuf = TerrainGl.bufCreate();
            cmdBufBytes = -1;
            visBytes = 0;
            cmdsDirty = true;
            viewBuf = TerrainGl.bufCreate();
            for (int i = 0; i < RING; i++) {
                readBuf[i] = TerrainGl.bufCreate();
            }
            for (int i = 0; i < batches.length; i++) {
                batches[i] = new Terrain.Batches();
            }
            Log.info("Terrain: occlusion test ready (GL 4.3 two-phase)");
            return true;
        } catch (Throwable t) {
            Log.warn("Terrain: occlusion unavailable: " + t);
            supported = false;
            return false;
        }
    }

    static void delete() {
        earlyDepth = null;
        interiorView = null;
        DeviceTerrain.delete();
        if (program != 0) {
            TerrainGl.programDelete(program);
            TerrainGl.vaoDelete(vao);
            for (int b : new int[]{streamBuf, boxBuf, rangeBuf, visBuf, viewBuf, testBuf}) {
                TerrainGl.bufDelete(b);
            }
            for (int i = 0; i < SLOTS; i++) {
                TerrainGl.bufDelete(slotBuf[i]);
                TerrainGl.fenceDelete(slotFence[i]);
                slotBuf[i] = 0;
                slotMap[i] = 0;
                slotCap[i] = 0;
                slotFence[i] = 0;
                copyEnd[i] = 0;
            }
            streamBuf = 0;
            cmdBuf = 0;
            slot = -1;
            for (int i = 0; i < RING; i++) {
                TerrainGl.bufDelete(readBuf[i]);
                readMap[i] = 0;
                readCap[i] = 0;
                readPending[i] = false;
                TerrainGl.fenceDelete(fence[i]);
                fence[i] = 0;
                readSecs[i] = null;
            }
            program = 0;
        }
        builtFrame = -1;
        lastHidden = 0;
        java.util.Arrays.fill(skippedRead, 0L);
        gatherDirty = true;
        gatherFull = true;
        listsDirty = true;
        gList = null;
        lcx = Double.NaN;
        acx = Double.NaN;
        aex = Double.NaN;
        for (SectionData d : DIRTY) {
            d.occDirty = false;
        }
        DIRTY.clear();
        FACE_Q.clear();
        patchCount = 0;
    }

    private static void grow() {
        int c = secs.length * 2;
        secs = java.util.Arrays.copyOf(secs, c);
        secObj = java.util.Arrays.copyOf(secObj, c);
        layerMask = java.util.Arrays.copyOf(layerMask, c);
        ox = java.util.Arrays.copyOf(ox, c);
        forcedA = java.util.Arrays.copyOf(forcedA, c);
        fogA = java.util.Arrays.copyOf(fogA, c);
        oy = java.util.Arrays.copyOf(oy, c);
        oz = java.util.Arrays.copyOf(oz, c);
        phase1 = java.util.Arrays.copyOf(phase1, c);
        testIndex = java.util.Arrays.copyOf(testIndex, c);
        fEv = java.util.Arrays.copyOf(fEv, c);
        fOk = java.util.Arrays.copyOf(fOk, c);
        fEye = java.util.Arrays.copyOf(fEye, 3 * c);
        fB = java.util.Arrays.copyOf(fB, FACE_BOUNDS * c);
        uHas = java.util.Arrays.copyOf(uHas, c);
        uB = java.util.Arrays.copyOf(uB, 6 * c);
        sIdx = java.util.Arrays.copyOf(sIdx, c);
    }

    private static void ensureCmds(int n) {
        if (n > cmdCap) {
            int c = Math.max(n * 2, 4096);
            cmds = MemoryUtil.nmemRealloc(cmds, (long) CMD * c);
            cmdCap = c;
        }
    }

    private static void ensureRanges(int n) {
        if (n > rangeCap || ranges == 0) {
            int c = Math.max(n * 2, 1024);
            ranges = MemoryUtil.nmemRealloc(ranges, (long) rangeStride * c);
            rangeCap = c;
        }
    }
}
