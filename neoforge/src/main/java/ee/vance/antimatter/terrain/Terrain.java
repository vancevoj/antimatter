package ee.vance.antimatter.terrain;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.shaders.Uniform;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.present.GpuSpan;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import it.unimi.dsi.fastutil.objects.ObjectLists;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.BlockPos;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Antimatter Terrain: a region-based draw path for vanilla's chunk sections.
 *
 * <p>Vanilla compiles sections on worker threads into one mesh per chunk layer and draws every visible section with
 * its own uniform upload, vertex array bind and draw call. Here the meshing stays vanilla; only the last step of an
 * upload (the GL write) and the draw loop change:
 * <ul>
 *   <li>Each mesh goes into the shared vertex buffer of its region (8x4x8 sections) at a sub-allocated range.</li>
 *   <li>Each region draws with one {@code glMultiDrawElementsBaseVertex} per layer (GL 3.2 core). The per-section
 *       camera offset comes from a texture buffer indexed by the slot written into each vertex (works on GL 3.2 and
 *       macOS 4.1: no draw ID, no base instance needed).</li>
 *   <li>Opaque layers group draws by region (order does not change pixels there, except exact depth ties between two
 *   sections). Blended layers (translucent, tripwire) keep vanilla's exact section order:
 *       only consecutive sections of one region share a multi-draw.</li>
 * </ul>
 *
 * <p>Failure: any throwable switches the feature off for the session and every section is rebuilt for vanilla's own
 * buffers (allChanged); until that has run, terrain is not drawn (never garbage).
 *
 * <p>Ideas credited: regions plus multi-draw and shared quad indices are common practice; the region size, upload
 * budgets and facing buckets follow Horizon's renderer notes (crate horizon-client-render, MIT).
 */
public final class Terrain {
    /** Chunk layers this session (vanilla has 5; mods such as Veil add more through RenderType.chunkBufferLayers). */
    public static int LAYERS = 5;
    /** Per layer: no blending (opaque: depth test decides, face skip allowed). */
    static boolean[] orderFree = new boolean[5];
    /** Per layer: vanilla walks the visible list backwards (translucent). */
    static boolean[] reverse = new boolean[5];
    /** Per layer: the store owns its meshes and draws it; otherwise vanilla's own buffers and loop do, untouched. */
    static boolean[] owned = new boolean[5];
    /** Index of the solid layer (phase 1 of occlusion runs there), -1 if missing. */
    static int solidIndex = 0;
    /** Layers that showed this session they cannot be multi-drawn (format or shader): vanilla path from then on. */
    private static final java.util.Set<RenderType> VANILLA_LAYERS = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    static final int FORMAT_BLOCK = 0;
    static final int FORMAT_COMPACT = 1;
    static final int FORMAT_FIXED = 2;
    /**
     * A shader pack is selected: every vertex page has the pack stream ({@link ExtVertex}) beside the base stream, and
     * meshes are prepared with its records. Bound only while the pack draws ({@link #packStreamBound}).
     */
    private static volatile boolean packStream;
    /** The host's terrain vertex the store last applied (a new one: pack stream on or off, sections rebuilt). */
    private static ee.vance.antimatter.api.ShaderBridge.TerrainVertex appliedTv;
    /** Per layer, the layout of the pack stream for {@link #appliedTv} (packed, or the full record). */
    private static volatile ExtVertex.Layout[] sideLayouts = new ExtVertex.Layout[0];

    /**
     * Records of a layer made in layout {@code l} are what its current pack stream reads: its layout, its full fallback,
     * or its layout reading UV2 or the colour from the base stream (pack dedup).
     */
    static boolean sideFits(int layer, ExtVertex.Layout l) {
        ExtVertex.Layout cur = sideLayout(layer);
        return l == cur || !cur.full() && (l == ExtVertex.FULL_SCALED || l.plain == cur);
    }

    /** The pack stream layout a layer's new section records are made in (MeshPrep, worker threads). */
    static ExtVertex.Layout sideLayout(int layer) {
        ExtVertex.Layout[] a = sideLayouts;
        return layer >= 0 && layer < a.length && a[layer] != null ? a[layer] : ExtVertex.FULL;
    }

    /** The pack stream layout of every layer for a terrain vertex (the programs drawing a layer decide its attributes). */
    private static ExtVertex.Layout[] layoutsFor(ee.vance.antimatter.api.ShaderBridge.TerrainVertex tv) {
        ExtVertex.Layout[] out = new ExtVertex.Layout[LAYERS];
        boolean on = packCompactHost();
        for (int l = 0; l < out.length; l++) out[l] = ExtVertex.layoutFor(tv, on, layerCode(l));
        return out;
    }

    /** The ShaderBridge.LAYER_* code of a store layer, 0 for a layer without one (tripwire, other mods' layers). */
    private static int layerCode(int l) {
        RenderType[] types = layerTypes;
        RenderType t = types == null || l >= types.length ? null : types[l];
        if (t == RenderType.solid()) return ee.vance.antimatter.api.ShaderBridge.LAYER_SOLID;
        if (t == RenderType.cutoutMipped()) return ee.vance.antimatter.api.ShaderBridge.LAYER_CUTOUT_MIPPED;
        if (t == RenderType.cutout()) return ee.vance.antimatter.api.ShaderBridge.LAYER_CUTOUT;
        if (t == RenderType.translucent()) return ee.vance.antimatter.api.ShaderBridge.LAYER_TRANSLUCENT;
        return 0;
    }

    /** The pack stream layouts for logs: one size per layer. */
    private static String sideDesc(ExtVertex.Layout[] layouts) {
        StringBuilder b = new StringBuilder();
        for (int l = 0; l < layouts.length; l++) {
            if (b.length() > 0) b.append(", ");
            b.append(layerTypes != null && l < layerTypes.length ? shortName(layerTypes[l]) : "layer " + l).append(' ').append(layouts[l]);
        }
        return b.toString();
    }

    /**
     * A shader host is registered that decodes compact pack vertices ({@code ShaderBridge.packCompact}): the base
     * stream keeps exact fixed point positions with a pack selected.
     */
    static boolean packCompactHost() {
        return CompactVertex.packCompactHost();
    }

    /** The base stream may stay fixed point with this terrain vertex: none, or a packed one for a host that decodes it. */
    private static boolean fixedWithPack(ee.vance.antimatter.api.ShaderBridge.TerrainVertex tv) {
        return packCompactHost() && (tv == null || tv.packed());
    }
    /** 20 bytes: positions and UVs as exact 16 bit integers (only meshes for which that is lossless). */
    static final Stats STATS = new Stats();

    private static final int NOT_STARTED = 0;
    private static final int ACTIVE = 1;
    private static final int VANILLA = 2;
    /** Failed or switching: draw nothing until allChanged has rebuilt every section. */
    private static final int PENDING = 3;

    private static volatile int state = NOT_STARTED;
    private static volatile int format = FORMAT_BLOCK;
    private static volatile int stride = 32;
    static volatile boolean mergeFaces;
    private static boolean restartScheduled;
    /** The scheduled restart only switches the vertex format: the terrain shader variants stay (they do not depend on it). */
    private static boolean restartKeepsShaders;

    private static final Long2ObjectOpenHashMap<Region> REGIONS = new Long2ObjectOpenHashMap<>();
    static final AtomicLong SEQ = new AtomicLong();
    private static final ConcurrentLinkedQueue<RenderSection> RECOMPILED = new ConcurrentLinkedQueue<>();
    private static RenderType[] layerTypes;

    // current renderSectionLayer call
    private static boolean handling;
    private static int curLayer = -1;
    private static RenderType curType;
    private static double camX;
    private static double camY;
    private static double camZ;
    private static Matrix4f curFrustum;
    private static Matrix4f curProj;
    private static ObjectArrayList<RenderSection> curList;
    private static long layerStart;
    private static final ObjectListIterator<RenderSection> EMPTY = ObjectLists.<RenderSection>emptyList().listIterator();

    // frame
    private static long frame;
    private static long offsetsFrame = -1;
    private static double offX = Double.NaN;
    private static double offY;
    private static double offZ;
    private static int offSize = -1;
    private static boolean offsetsOk;
    /** What the last offset table was made from: the list, its stamp, the store version and the UBO mode. */
    private static Object offList;
    private static long offStamp;
    private static int offVersion;
    private static boolean offUbo;
    /** Frames whose offset table was kept from an earlier frame. */
    static long offsetsKept;
    private static long stamp;

    /**
     * One counter for every per-frame mark the store and its occlusion paths write ({@code Region.Layer.mark} is
     * written by both): separate counters can meet at the same value and revive a stale batch index (an
     * ArrayIndexOutOfBoundsException in Occlusion.buildList while new terrain loaded fast).
     */
    static long nextStamp() {
        return ++stamp;
    }
    private static final GpuSpan GPU_OPAQUE = new GpuSpan();
    private static boolean gpuOpaqueOpen;
    private static final GpuSpan GPU_BLENDED = new GpuSpan();
    private static boolean gpuBlendedOpen;
    private static boolean spans;

    private Terrain() {
    }

    // ---------------------------------------------------------------- state

    /** Render thread: does the store own section meshes right now? Starts the store on first use. */
    public static boolean ownsUploads(int layer) {
        if (state == NOT_STARTED) {
            start();
        }
        boolean[] own = owned;
        return state == ACTIVE && layer < own.length && own[layer];
    }

    /**
     * Store version: changes wherever what a draw list reads can change (section data and its ranges, region offsets,
     * arenas and their layers, compiled meshes, restarts). A layer's draw list is reused only while it is unchanged.
     */
    private static volatile int storeVersion; // written on worker threads too (a mesh published there)

    /** Something a draw list reads changed: every layer builds its list again. */
    public static void storeChanged() {
        storeVersion++;
    }

    private static boolean restoreLayerProgram;

    private static void start() {
        storeChanged();
        if (!Feature.TERRAIN.on()) {
            state = VANILLA;
            return;
        }
        try {
            if (!TerrainGl.coreRegions()) {
                Guard.disable(Feature.TERRAIN, "needs GL 3.2 (base vertex draws, texture buffers, buffer copies)");
                state = VANILLA;
                return;
            }
            setupLayers();
            restoreLayerProgram = ee.vance.antimatter.core.ForeignPatches.touching(
                    "net.minecraft.client.renderer.LevelRenderer", "renderSectionLayer") != null;
            if (restoreLayerProgram) {
                Log.info("Terrain: restoring the original layer shader for mod hooks");
            }
            // the base stream is what vanilla's shaders need, pack or no pack: a selected pack's data is a second stream,
            // so a pack drawing now (its shaders read Normal) does not make the base 32 bytes for when it is off again
            appliedTv = ee.vance.antimatter.api.ShaderBridge.terrainVertex();
            packStream = extWanted();
            dataSince = dataMissing = packStream ? System.nanoTime() : 0;
            sideLayouts = layoutsFor(appliedTv);
            // a host that decodes compact pack vertices keeps the exact fixed point base (positions off the grid stay
            // floats, CompactVertex.exact), so selecting a pack later rebuilds sections but does not restart the store
            boolean fixed = !packStream && ee.vance.antimatter.api.ShaderBridge.host() == null || fixedWithPack(appliedTv);
            boolean compact = Feature.TERRAIN_COMPACT.on();
            for (int l = 0; l < LAYERS; l++) {
                if (owned[l]) {
                    TerrainShaders.get(l, vanillaShader(l));
                    fixed &= TerrainShaders.fixedSafe(l);
                    compact &= TerrainShaders.compactSafe(l) || packStreamBound();
                }
            }
            compact &= !fullFormat; // another camera's shader (ShadowDraw) reads full vertices
            if (compact && packStreamBound() && !TerrainShaders.compactWithoutPack()) {
                compact = false;
                Log.info("Terrain: keeping full vertices for shader toggles because the regular layers need them");
            }
            format = compact ? FORMAT_COMPACT : FORMAT_BLOCK;
            if (compact && fixed && !floatPositions)
                format = FORMAT_FIXED;
            stride = strideOf(format);
            // counters only: the base the pack stream had beside it before compact pack vertices (28 or 32 bytes)
            legacyPackBase = ee.vance.antimatter.api.ShaderBridge.host() != null && Feature.TERRAIN_COMPACT.on() && !fullFormat
                    && TerrainShaders.compactWithoutPack() ? 28 : 32;
            var solid = solidIndex < 0 ? null : TerrainShaders.current(solidIndex);
            mergeFaces = Feature.TERRAIN_TILES.on() && !fullFormat && !packStream && solid != null && solid.tileRepeat
                    && !ee.vance.antimatter.api.ShaderBridge.packActive();
            Pages.setSide(packStream ? sideLayouts : null);
            Staging.init();
            SecOffsets.init();
            state = ACTIVE;
            Log.info("Terrain: region store on (" + stride + " byte vertices" + (packStream ? ", shader pack stream beside (" + sideDesc(sideLayouts) + ")" : "")
                    + (format == FORMAT_FIXED && CompactVertex.exact() ? ", exact positions" + (CompactVertex.OFF_GRID ? " (24 B off grid)" : " (28 B off grid)") : "") + ", layers " + layerNames() + ", path " + "multi" + ", face skip "
                    + (Feature.TERRAIN_FACE_SKIP.on() ? "on" : "off") + ", occlusion " + (Feature.TERRAIN_OCCLUSION.on() ? "on" : "off") + ")");
        } catch (Throwable t) {
            Guard.fail(Feature.TERRAIN, t);
            state = VANILLA;
        }
    }

    /**
     * Any number of chunk layers. Vanilla's five are drawn by the store; a layer another mod adds (Veil adds two) keeps
     * vanilla's own buffers and loop, through its own render state, in the order the game calls it. A layer that turns
     * out not to fit (mesh format, shader) joins it for the rest of the session.
     */
    private static void setupLayers() {
        layerTypes = RenderType.chunkBufferLayers().toArray(new RenderType[0]);
        int n = layerTypes.length;
        if (n != LAYERS || orderFree.length != n) {
            orderFree = new boolean[n];
            reverse = new boolean[n];
            owned = new boolean[n];
            TerrainShaders.resize(n);
            Pages.resize(n);
            STATS.resize(n);
            LAYERS = n;
        }
        solidIndex = -1;
        for (int l = 0; l < n; l++) {
            RenderType t = layerTypes[l];
            boolean opaque = t == RenderType.solid() || t == RenderType.cutoutMipped() || t == RenderType.cutout();
            boolean known = opaque || t == RenderType.translucent() || t == RenderType.tripwire();
            orderFree[l] = opaque;
            reverse[l] = t == RenderType.translucent();
            owned[l] = known && !VANILLA_LAYERS.contains(t);
            if (t == RenderType.solid() && owned[l]) {
                solidIndex = l;
            }
        }
    }

    private static boolean layersChanged() {
        java.util.List<RenderType> now = RenderType.chunkBufferLayers();
        RenderType[] had = layerTypes;
        if (had == null || now.size() != had.length) {
            return true;
        }
        for (int i = 0; i < had.length; i++) {
            if (now.get(i) != had[i]) {
                return true;
            }
        }
        return false;
    }

    /** A layer cannot be multi-drawn after all: vanilla path for it from now on, everything rebuilt. */
    static void giveLayerToVanilla(int l, String why) {
        if (l >= 0 && l < LAYERS && VANILLA_LAYERS.add(layerTypes[l])) {
            Log.info("Terrain: layer " + layerTypes[l] + " drawn by vanilla from now on (" + why + ")");
            scheduleRestart();
        }
    }

    private static String layerNames() {
        StringBuilder sb = new StringBuilder();
        for (int l = 0; l < LAYERS; l++) {
            sb.append(l == 0 ? "" : " ").append(shortName(layerTypes[l])).append(owned[l] ? "" : "(vanilla)");
        }
        return sb.toString();
    }

    private static String shortName(RenderType t) {
        String name = String.valueOf(t); // "RenderType[solid:CompositeState[...]]"
        if (name.startsWith("RenderType[")) {
            name = name.substring("RenderType[".length());
        }
        int i = name.indexOf(':');
        int j = name.indexOf('[');
        int cut = i < 0 ? j : j < 0 ? i : Math.min(i, j);
        return cut > 0 ? name.substring(0, cut) : name;
    }

    static boolean stockTranslucent() {
        int l = layerIndex(RenderType.translucent());
        if (l < 0 || !owned[l]) return false;
        var v = TerrainShaders.current(l);
        return v != null && v.stockTranslucent && v.from == vanillaShader(l);
    }

    static boolean stockCutouts() {
        int matches = 0;
        for (int l = 0; l < layerTypes.length; l++) {
            if (layerTypes[l] != RenderType.cutoutMipped() && layerTypes[l] != RenderType.cutout()) continue;
            var v = TerrainShaders.current(l);
            if (!owned[l] || v == null || !v.stockCutout || v.from != vanillaShader(l)) return false;
            matches++;
        }
        return matches == 2;
    }

    static ShaderInstance vanillaShader(int layer) {
        RenderType t = layerTypes[layer];
        if (t == RenderType.solid()) {
            return GameRenderer.getRendertypeSolidShader();
        } else if (t == RenderType.cutoutMipped()) {
            return GameRenderer.getRendertypeCutoutMippedShader();
        } else if (t == RenderType.cutout()) {
            return GameRenderer.getRendertypeCutoutShader();
        } else if (t == RenderType.translucent()) {
            return GameRenderer.getRendertypeTranslucentShader();
        } else if (t == RenderType.tripwire()) {
            return GameRenderer.getRendertypeTripwireShader();
        }
        return null;
    }

    /** Any failure: off for the session, every section rebuilt into vanilla's buffers. */
    static void fail(Throwable t) {
        Guard.fail(Feature.TERRAIN, t);
        scheduleRestart();
    }

    /** A shader of another camera's pass reads full vertices: 32 byte vertices from now on, everything rebuilt. */
    private static boolean fullFormat;

    /** A shader of another camera's pass cannot decode fixed point positions: float position vertices from now on. */
    private static boolean floatPositions;

    static void requestFloatPositions() {
        if (!floatPositions) {
            floatPositions = true;
            if (format == FORMAT_FIXED) {
                scheduleRestart();
            }
        }
    }

    static void requestFullFormat() {
        if (!fullFormat) {
            fullFormat = true;
            if (format != FORMAT_BLOCK || mergeFaces) {
                scheduleRestart();
            }
        }
    }

    /** Rebuild every section after the store changes mode or format (also the failure path). */
    private static void scheduleRestart() {
        scheduleRestart(false);
    }

    /** {@code keepShaders}: only the vertex format changes, the layers' shader variants are kept. */
    private static void scheduleRestart(boolean keepShaders) {
        restartKeepsShaders = restartScheduled ? restartKeepsShaders && keepShaders : keepShaders;
        storeChanged();
        if (state == ACTIVE) {
            state = PENDING;
        }
        if (restartScheduled) {
            return;
        }
        restartScheduled = true;
        TO_MARK.clear(); // everything is built anew
        Minecraft.getInstance().execute(() -> {
            restartScheduled = false;
            try {
                var lr = Minecraft.getInstance().levelRenderer;
                if (Minecraft.getInstance().level != null) {
                    lr.allChanged(); // releases every section (our release hook frees its ranges), then new sections compile
                }
            } catch (Throwable t) {
                Log.error("Terrain: rebuild after switch failed", t);
            }
            clearAll(restartKeepsShaders);
            restartKeepsShaders = false;
            state = NOT_STARTED; // next upload decides again (feature off or failed: vanilla)
        });
    }

    private static void clearAll(boolean keepShaders) {
        DistantSurface.close();
        mergeFaces = false;
        for (Region r : REGIONS.values()) {
            r.delete();
        }
        REGIONS.clear();
        Pages.deleteAll();
        SecOffsets.delete();
        QuadIndex.delete();
        Offsets.delete();
        DrawOffsets.delete();
        Occlusion.delete();
        QueryOcclusion.delete();
        Staging.delete();
        OcclusionGate.reset();
        if (!keepShaders) {
            TerrainShaders.closeAll();
        }
        ShadowDraw.deleteAll();
    }

    // ---------------------------------------------------------------- uploads

    /** Worker thread, inside uploadSectionLayer: repack and stamp the mesh before it waits for the render thread. */
    public static void prepareOnWorker(MeshData mesh, VertexBuffer vb) {
        boolean[] own = owned;
        if (state != ACTIVE || !(vb instanceof TerrainBuffer tb) || tb.antimatter$owner() == null
                || tb.antimatter$layer() >= own.length || !own[tb.antimatter$layer()]) {
            return;
        }
        MeshData.DrawState ds = mesh.drawState();
        if (ds.format() != DefaultVertexFormat.BLOCK || ds.mode() != VertexFormat.Mode.QUADS) {
            return; // not ours to prepare: the upload hands the layer to vanilla
        }
        try {
            BlockPos o = tb.antimatter$owner().getOrigin();
            int slot = Region.slot(o.getX() >> 4, o.getY() >> 4, o.getZ() >> 4);
            int layer = tb.antimatter$layer(), layout = format;
            long source = MemoryUtil.memAddress(mesh.vertexBuffer());
            MeshPrep.Info info = null;
            if (mergeFaces && layer == solidIndex && !packStream && Feature.TERRAIN_TILES.on()
                    && ds.vertexCount() % 4 == 0 && ds.indexCount() == ds.vertexCount() / 4 * 6
                    && mesh.indexBuffer() == null && ds.vertexCount() <= mesh.vertexBuffer().remaining() / 32) {
                try {
                    info = TileMesh.prepare(source, ds.vertexCount() / 4, layer, slot, layout);
                } catch (Throwable t) {
                    Guard.fail(Feature.TERRAIN_TILES, t);
                }
            }
            if (info == null) {
                info = MeshPrep.prepare(source, ds.vertexCount(), mesh.indexBuffer() != null, layer, slot,
                        layout, packStream, ((TerrainMesh) mesh).antimatter$ext(), true);
            }
            ((TerrainMesh) mesh).antimatter$info(info);
            if (Staging.workerStaging()) {
                // copy the prepared vertices into the mapped staging buffer here, so the render thread only records a GPU copy;
                // the size comes from the format this mesh was prepared in (the store may switch format meanwhile: the
                // render thread then prepares the mesh again, and this copy never reads past what was prepared)
                int bytes = (info.tiles != 0 ? info.tileVertices : ds.vertexCount()) * info.stride();
                info.stagedBytes = bytes;
                info.staging = Staging.put(info.tiles != 0 ? info.tiles : source, bytes, info);
            }
        } catch (Throwable t) {
            // leave it to the render thread, which prepares unstamped meshes itself
        }
    }

    /** Any thread: a mesh is closed; a staged copy that was never uploaded goes back to the staging buffer. */
    public static void meshClosed(MeshPrep.Info info) {
        info.freeSide();
        int staged = info.staging;
        if (staged >= 0) {
            info.staging = -1;
            Staging.drop(staged, info);
        }
    }

    /**
     * Render thread, replaces VertexBuffer.upload for section buffers. Closes the mesh unless in dual mode. False: not
     * taken (the layer goes to vanilla), vanilla uploads it as usual.
     */
    public static boolean upload(VertexBuffer vb, RenderSection s, int layer, MeshData mesh) {
        MeshData.DrawState ds0 = mesh.drawState();
        if (ds0.format() != DefaultVertexFormat.BLOCK || ds0.mode() != VertexFormat.Mode.QUADS) {
            giveLayerToVanilla(layer, "mesh format " + ds0.mode());
            return false;
        }
        try {
            if (Oled.staleUpload(s, mesh)) {
                STATS.oledStale++; // built before its section gave its memory back (OLED world): a newer build follows
            } else if (!vb.isInvalid()) {
                doUpload(s, layer, mesh);
            }
        } catch (Throwable t) {
            fail(t);
        } finally {
            mesh.close();
        }
        return true;
    }

    private static void doUpload(RenderSection s, int layer, MeshData mesh) {
        storeChanged();
        MeshData.DrawState ds = mesh.drawState();
        if (ds.format() != DefaultVertexFormat.BLOCK || ds.mode() != VertexFormat.Mode.QUADS) {
            throw new IllegalStateException("unexpected section mesh " + ds.format() + " " + ds.mode());
        }
        BlockPos o = s.getOrigin();
        int sx = o.getX() >> 4;
        int sy = o.getY() >> 4;
        int sz = o.getZ() >> 4;
        long key = Region.key(sx, sy, sz);
        int slot = Region.slot(sx, sy, sz);
        TerrainSection ts = (TerrainSection) s;
        SectionData d = ts.antimatter$terrain();
        if (d == null) {
            d = new SectionData();
            ts.antimatter$terrain(d);
        }
        if (d.region != null && (d.region.key != key || d.slot != slot)) {
            release(s);
        }
        Region r = d.region;
        if (r == null) {
            r = REGIONS.get(key);
            if (r == null) {
                r = new Region(key);
                REGIONS.put(key, r);
            }
            d.region = r;
            d.slot = slot;
            r.sections++;
            r.members[slot] = d;
        }
        ShadowDraw.changed(r, slot);
        Pages.Page prevPage = d.page[layer];
        freeLayer(d, layer);

        int vertexCount = ds.vertexCount();
        ByteBuffer vbuf = mesh.vertexBuffer();
        long addr = MemoryUtil.memAddress(vbuf);
        MeshPrep.Info info = ((TerrainMesh) mesh).antimatter$info();
        if (info != null && info.tiles != 0) {
            if (info.format != format || !mergeFaces || packStream || layer != solidIndex || !Feature.TERRAIN_TILES.on()) {
                // Layer or shader changed while the worker was building. Drop only the alternate mesh.
                meshClosed(info);
                ((TerrainMesh) mesh).antimatter$info(null);
                info = null;
            } else {
                addr = info.tiles;
                vertexCount = info.tileVertices;
            }
        }
        if (info == null || info.format != format || packStream != (info.side != 0)
                || info.side != 0 && !sideFits(layer, info.sideLayout)) {
            if (info != null) meshClosed(info);
            info = MeshPrep.prepare(mesh, layer, slot, format, packStream);
            ((TerrainMesh) mesh).antimatter$info(info); // the mesh's close frees what the info holds
            STATS.preparedOnRender++;
        } else if (info.slot != slot && !info.compactOnCopy) {
            info.updateSlot(addr, vertexCount, slot);
        }
        int indexCount = info.tiles != 0 ? vertexCount / 4 * 6 : ds.indexCount();
        int vstride = info.stride();
        Region.Layer rl = r.layer(layer);
        // pack stream fallback records (full, mean UV scaled) and pack dedup layouts get their own pools (Pages.streamOf)
        int stream = Pages.streamOf(info.baseStream(), info.side != 0 ? info.sideLayout : null);
        Pages.Page pg = Pages.alloc(layer, stream, vstride, vertexCount, prevPage);
        int vStart = Pages.allocStart;
        if (CompactIndices.ENABLED && !CompactIndices.fits(vertexCount, indexCount)) pg.requireWide();
        d.page[layer] = pg;
        int staged = info.staging;
        if (staged >= 0 && info.slot == slot && info.stagedBytes == vertexCount * vstride
                && Staging.current(info)) {
            info.staging = -1; // consumed: freed after this frame's copies have run
            Staging.copyTo(staged, info.stagedBytes, pg.vertices, vStart);
        } else {
            if (staged >= 0) {
                info.staging = -1;
                Staging.drop(staged, info);
            }
            // The ring was full, replaced, or the section moved. Only now consume the original vertices.
            if (info.compactOnCopy) info.encode(addr, addr, vertexCount, slot);
            pg.vertices.upload(vStart, addr, (long) vertexCount * vstride);
        }
        if (pg.vertices.side != 0) {
            // records in another layout than the page's (never expected: the stream follows the layout) count as missing
            boolean sideOk = info.side != 0 && info.sideLayout == pg.layout && info.sideLayout.stride == pg.vertices.sideUnit;
            if (sideOk) {
                pg.vertices.uploadSide(vStart, info.side, (long) vertexCount * pg.vertices.sideUnit);
            }
            d.sideData[layer] = sideOk && info.recorded ? ((TerrainMesh) mesh).antimatter$extFor() : null;
            if (d.sideData[layer] != appliedTv && d.sideFor != appliedTv) {
                // compiled before the pack stream (or its block data) existed, or with the data of the pack before (it was being
                // built while the pack changed, so nobody could mark it): drawn as is while shaders are off, built
                // again for the stream; once per terrain vertex, so a mesher that records nothing never loops
                d.sideFor = appliedTv;
                s.setDirty(false);
                STATS.sideMissing++;
            }
        } else d.sideData[layer] = null;
        rl.sections++;
        d.vStart[layer] = vStart;
        d.vCount[layer] = vertexCount;
        d.copiesOnly[layer] = ((TerrainMesh) mesh).antimatter$copiesOnly();
        d.iCount[layer] = indexCount;
        d.iBytes[layer] = ds.indexType().bytes;
        d.planes[layer] = info.planes;
        d.qbins[layer] = info.qbins;
        d.drawMask[layer] = 0;
        d.faceEval = 0;
        // The worker already visited every face to classify it.
        d.binsPresent[layer] = info.present;
        d.bounds[layer] = info.bounds;
        d.boundsChanged();
        ByteBuffer ib = mesh.indexBuffer();
        if (ib != null) {
            int n = ds.indexCount();
            watch("upload seq " + (SEQ.get() + 1), s, layer, ib, ds.indexType().bytes, n);
            Arena ia = pg.indices(n);
            int iStart = ia.alloc(n);
            uploadIndices(ia, iStart, ib, ds.indexType().bytes, n, vertexCount);
            d.iStart[layer] = iStart;
            d.iCap[layer] = n;
            d.iValid[layer] = n;
            d.lastIndices[layer] = copyOf(ib);
            d.sorted = null;
        } else {
            QuadIndex.ensure(indexCount / 6 + 1);
            d.iStart[layer] = -1;
        }
        d.seq[layer] = SEQ.incrementAndGet();
        Occlusion.sectionChanged(d);
        if (info.tiles != 0) {
            STATS.mergedQuads += (ds.vertexCount() - vertexCount) / 4;
            STATS.mergedMeshes++;
        }
        STATS.uploads++;
        if (layer == solidIndex) STATS.sourceQuads += ds.vertexCount() / 4;
        STATS.uploadBytes += (long) vertexCount * vstride;
        CompactVertex.uploaded(info, vertexCount);
        if (pg.vertices.side != 0) CompactVertex.packUploaded(info, vertexCount, vstride, compactWithoutPackStride());
        STATS.quadsResident += vertexCount / 4;
    }

    /** Render thread, replaces VertexBuffer.uploadIndexBuffer for section buffers (translucent resorts). Closes unless dual. */

    private static void watch(String what, RenderSection s, int layer, ByteBuffer ib, int bytes, int n) {
    }

    public static void uploadSorted(VertexBuffer vb, RenderSection s, int layer, ByteBufferBuilder.Result result) {
        storeChanged();
        long t0 = System.nanoTime();
        try {
            SectionData d = ((TerrainSection) s).antimatter$terrain();
            if (!vb.isInvalid() && d != null && d.region != null && d.vCount[layer] > 0) {
                Pages.Page pg = d.page[layer];
                ByteBuffer b = result.byteBuffer();
                byte[] last = d.lastIndices[layer];
                if (Feature.TERRAIN_RESORT_SKIP.on() && last != null && d.iStart[layer] >= 0 && last.length == b.remaining()
                        && b.mismatch(ByteBuffer.wrap(last)) == -1) {
                    STATS.resortsSkipped++; // the new order is the order already on the GPU
                    d.sorted = sortedMemo(s, b, d.iBytes[layer]);
                    return;
                }
                int bytes = d.iBytes[layer];
                int n = b.remaining() / bytes;
                Arena ia = pg.indices(n);
                if (d.iStart[layer] < 0 || n > d.iCap[layer]) {
                    if (d.iStart[layer] >= 0) {
                        ia.free(d.iStart[layer], d.iCap[layer]);
                    }
                    d.iStart[layer] = ia.alloc(n);
                    d.iCap[layer] = n;
                }
                uploadIndices(ia, d.iStart[layer], b, bytes, n, d.vCount[layer]);
                d.iValid[layer] = n;
                if (!Occlusion.sortedChanged(d, layer)) {
                    Occlusion.sectionChanged(d); // not patchable in place: its lists are built again
                }
                d.lastIndices[layer] = copyOf(b);
                d.sorted = sortedMemo(s, b, bytes);
                STATS.resorts++;
            }
        } catch (Throwable t) {
            fail(t);
        } finally {
            result.close();
            STATS.sortedUploadNanos += System.nanoTime() - t0;
        }
    }

    /** Render thread: time of one vanilla resortTransparency call (scheduling a resort task, or the gate saying no need). */
    public static void resortTimed(long nanos) {
        STATS.resortCalls++;
        STATS.resortNanos += nanos;
    }

    private static ByteBuffer scratch;

    private static byte[] copyOf(ByteBuffer b) {
        byte[] a = new byte[b.remaining()];
        b.get(b.position(), a);
        return a;
    }

    /**
     * Indices as int32 into the region's index arena. A triangle that names a vertex at or past {@code vertices} (a
     * resort computed for an older, larger mesh) is made degenerate: in vanilla those reads fall outside the section's
     * own vertex buffer, in the store they would reach a neighbour's vertices.
     */
    private static void uploadIndices(Arena ia, int start, ByteBuffer src, int bytes, int n, int vertices) {
        long from = MemoryUtil.memAddress(src);
        long need = (long) n * 4;
        if (scratch == null || scratch.capacity() < need) {
            if (scratch != null) {
                MemoryUtil.memFree(scratch);
            }
            scratch = MemoryUtil.memAlloc((int) Math.max(need, 1 << 16));
        }
        long to = MemoryUtil.memAddress(scratch);
        boolean outside = false;
        for (int i = 0; i < n; i++) {
            int v = bytes == 4 ? MemoryUtil.memGetInt(from + 4L * i) : MemoryUtil.memGetShort(from + 2L * i) & 0xFFFF;
            outside |= v >= vertices;
            MemoryUtil.memPutInt(to + 4L * i, v);
        }
        if (outside) {
            for (int t = 0; t + 2 < n; t += 3) {
                long p = to + 4L * t;
                if (MemoryUtil.memGetInt(p) >= vertices || MemoryUtil.memGetInt(p + 4) >= vertices || MemoryUtil.memGetInt(p + 8) >= vertices) {
                    MemoryUtil.memPutInt(p, 0);
                    MemoryUtil.memPutInt(p + 4, 0);
                    MemoryUtil.memPutInt(p + 8, 0);
                }
            }
        }
        ia.upload(start, to, need);
    }

    private static void freeLayer(SectionData d, int layer) {
        storeChanged();
        if (d.vCount[layer] == 0 || d.region == null) {
            return;
        }
        Region r = d.region;
        Occlusion.sectionChanged(d);
        ShadowDraw.changed(r, d.slot);
        if (d.skipMask[layer] >= 0 && d.page[layer] != null && d.page[layer].indices != null) {
            d.page[layer].freeSkip(d.skipStart[layer], d.skipCap[layer]);
        }
        d.skipMask[layer] = -1;
        d.drawMask[layer] = 0;
        d.qbins[layer] = null;
        Pages.free(d.page[layer], d.vStart[layer], d.vCount[layer], d.iStart[layer], d.iCap[layer]);
        d.page[layer] = null;
        Region.Layer rl = r.layers[layer];
        if (rl != null && --rl.sections <= 0) {
            r.deleteLayer(layer);
        }
        STATS.quadsResident -= d.vCount[layer] / 4;
        d.vCount[layer] = 0;
        d.copiesOnly[layer] = false;
        d.iCount[layer] = 0;
        d.iStart[layer] = -1;
        d.iCap[layer] = 0;
        d.iValid[layer] = 0;
        d.planes[layer] = null;
        d.lastIndices[layer] = null;
        if (layer == layerIndex(RenderType.translucent())) {
            d.sorted = null;
        }
        d.bounds[layer] = null;
        d.boundsChanged();
    }

    /** Render thread: section moved (setOrigin) or released. Frees every range it holds. */
    public static void release(RenderSection s) {
        storeChanged();
        SectionData d = ((TerrainSection) s).antimatter$terrain();
        if (d == null || d.region == null) {
            return;
        }
        try {
            Occlusion.gatherChanged();
            for (int l = 0; l < LAYERS; l++) {
                freeLayer(d, l);
            }
            Region r = d.region;
            d.region = null;
            if (r.members[d.slot] == d) {
                r.members[d.slot] = null;
            }
            if (--r.sections <= 0) {
                r.delete();
                REGIONS.remove(r.key);
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** OLED world: bytes the section holds in the store (vertices and own indices); 0 = nothing resident. */
    static long sectionBytes(SectionData d) {
        if (d == null || d.region == null) {
            return 0;
        }
        long b = 0;
        for (int l = 0; l < LAYERS; l++) {
            if (d.vCount[l] > 0) {
                b += (long) d.vCount[l] * d.page[l].vertices.unit;
                if (d.iStart[l] >= 0) {
                    b += (long) d.iCap[l] * 4;
                }
            }
        }
        return b;
    }

    /** OLED world: CPU-side copies the store keeps for a section (sorted index copies), in bytes. */
    static long sectionCpuBytes(SectionData d) {
        if (d == null || d.region == null) {
            return 0;
        }
        long b = 0;
        for (byte[] a : d.lastIndices) {
            if (a != null) {
                b += a.length + 16;
            }
        }
        return b;
    }

    /** OLED world, render thread: the section gives its store ranges and CPU copies back. Returns the bytes freed. */
    static long evict(RenderSection s) {
        storeChanged();
        SectionData d = ((TerrainSection) s).antimatter$terrain();
        long b = sectionBytes(d);
        if (d != null && d.region != null) {
            release(s);
            d.sorted = null;
        }
        if (s instanceof SortedSection ss) {
            ss.antimatter$lastSort(null);
        }
        return b;
    }

    /** Any thread: a section published a new compile result. Ranges of layers it no longer has are freed later. */
    public static void compiled(RenderSection s) {
        if (state == ACTIVE) {
            ((TerrainSection) s).antimatter$compiledSeq(SEQ.get());
            RECOMPILED.add(s);
        }
    }

    private static void freeStale() {
        RenderSection s;
        while ((s = RECOMPILED.poll()) != null) {
            SectionData d = ((TerrainSection) s).antimatter$terrain();
            if (d == null || d.region == null) {
                continue;
            }
            Occlusion.sectionChanged(d); // its compiled layers (vanilla's emptiness test) may differ now
            long at = ((TerrainSection) s).antimatter$compiledSeq();
            var compiled = s.getCompiled();
            for (int l = 0; l < LAYERS; l++) {
                if (d.vCount[l] > 0 && d.seq[l] <= at && compiled.isEmpty(layerTypes[l])) {
                    freeLayer(d, l);
                    STATS.staleFreed++;
                }
            }
            if (d.empty()) {
                release(s);
            }
        }
    }

    /** The section's newest sorted order when it is exactly the index buffer {@code b} (first index of every quad), else null. */
    private static SortMemo sortedMemo(RenderSection s, ByteBuffer b, int bytes) {
        if (!Feature.TERRAIN_SORT_SKIP.on()) {
            return null;
        }
        try {
            SortMemo m = ((SortedSection) s).antimatter$lastSort();
            if (m == null || (bytes != 2 && bytes != 4)) {
                return null;
            }
            int[] order = m.order;
            int p = b.position();
            if ((long) order.length * 6 * bytes != b.remaining()) {
                return null;
            }
            for (int k = 0; k < order.length; k++) {
                int at = p + k * 6 * bytes;
                int first = bytes == 2 ? (b.getShort(at) & 0xFFFF) : b.getInt(at);
                if (first != order[k] * 4) {
                    return null;
                }
            }
            return m;
        } catch (Throwable t) {
            Guard.fail(Feature.TERRAIN_SORT_SKIP, t);
            return null;
        }
    }

    /**
     * Render thread, at the head of vanilla's RenderSection.resortTransparency: true when vanilla's sort for the
     * current camera provably returns the order already on the GPU (see {@link SortMemo#covers}), so the resort task
     * and its upload are not needed. Vanilla's caller still counts the section as resorted (same 15 per frame).
     * Only when no newer sort of the section is in flight and the order on the GPU belongs to the compiled mesh.
     */
    /**
     * Render thread, at the head of vanilla's RenderSection.resortTransparency: true when the section's translucent mesh
     * is only a shader pack's layer-move copies and the pack is not drawing. Vanilla then answers false as for a section
     * without translucent blocks: no resort and no count toward its 15 per frame, as without the copies (which have no
     * area for vanilla's shaders), so the other sections resort exactly when they would.
     */
    public static boolean onlyHiddenCopies(RenderSection s, RenderType type) {
        if (type != RenderType.translucent() || ee.vance.antimatter.api.ShaderBridge.packActive()) {
            return false;
        }
        SectionData d = ((TerrainSection) s).antimatter$terrain();
        int layer = layerIndex(type);
        return d != null && layer >= 0 && d.copiesOnly[layer] && d.vCount[layer] > 0;
    }

    public static boolean resortUnneeded(RenderSection s, RenderType type, net.minecraft.client.renderer.chunk.SectionRenderDispatcher disp) {
        if (type != RenderType.translucent() || !Feature.TERRAIN_SORT_SKIP.on() || !Feature.TERRAIN.on()) {
            return false;
        }
        try {
            SectionData d = ((TerrainSection) s).antimatter$terrain();
            SortMemo m = d == null ? null : d.sorted;
            if (m == null || ((SortedSection) s).antimatter$lastSort() != m) {
                return false;
            }
            int layer = layerIndex(type);
            if (layer < 0 || !ownsUploads(layer) || d.vCount[layer] == 0 || d.lastIndices[layer] == null) {
                return false; // the store does not hold this section's translucent indices (vanilla's buffer does)
            }
            net.minecraft.client.renderer.chunk.SectionRenderDispatcher.CompiledSection c = s.getCompiled();
            if (c.isEmpty(type)) {
                return false; // vanilla answers false here (and counts nothing): let it
            }
            com.mojang.blaze3d.vertex.MeshData.SortState st = ((ee.vance.antimatter.mixin.terrain.CompiledSectionSortAccess) c).antimatter$transparencyState();
            if (st == null || st.centroids() != m.centroids) {
                return false;
            }
            net.minecraft.world.phys.Vec3 cam = disp.getCameraPosition();
            BlockPos o = s.getOrigin();
            // the same floats as SectionRenderDispatcher.RenderSection.createVertexSorting
            float x = (float) (cam.x - (double) o.getX());
            float y = (float) (cam.y - (double) o.getY());
            float z = (float) (cam.z - (double) o.getZ());
            if (!m.covers(x, y, z)) {
                return false;
            }
            STATS.resortsGated++;
            return true;
        } catch (Throwable t) {
            Guard.fail(Feature.TERRAIN_SORT_SKIP, t);
            return false;
        }
    }

    /** Worker threads: vanilla's camera-relative sort point for this section, sorted by {@link ExactSort}. */
    public static com.mojang.blaze3d.vertex.VertexSorting exactSorting(RenderSection s) {
        if (!Feature.TERRAIN.on()) {
            return null;
        }
        try {
            var disp = Minecraft.getInstance().levelRenderer.getSectionRenderDispatcher();
            if (disp == null) {
                return null;
            }
            net.minecraft.world.phys.Vec3 cam = disp.getCameraPosition();
            BlockPos o = s.getOrigin();
            // the same floats as SectionRenderDispatcher.RenderSection.createVertexSorting
            return new ExactSort((float) (cam.x - (double) o.getX()), (float) (cam.y - (double) o.getY()), (float) (cam.z - (double) o.getZ()), (SortedSection) s);
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------------------------------------------------------- frame and draw

    public static void beginFrame() {
        DistantSurface.newFrame();
        frame++;
        if (state == ACTIVE) {
            Staging.frame();
        }
        double lastCpu = STATS.frameCpuNs / 1e6;
        double lastCulled = STATS.frameCulled;
        double lastSections = STATS.frameSections;
        STATS.endFrame();
        if (state == ACTIVE && Feature.TERRAIN_OCCLUSION.on()) {
            OcclusionGate.frame(frame, lastCpu, lastCulled, lastSections, gpuOpaqueMs() + gpuBlendedMs());
        }
        // GPU timer spans (4 timestamp queries and their reads per frame): only while the occlusion gate measures or
        // someone looks at the numbers; decided once per frame so a span never opens without its end.
        spans = ee.vance.antimatter.probe.Watch.on() || Feature.TERRAIN_OCCLUSION.on() && OcclusionGate.measuring();
        if (state == ACTIVE && (frame & 7) == 0) {
            try {
                maintain();
            } catch (Throwable t) {
                fail(t);
            }
        }
        if (state == ACTIVE) {
            try {
                Pages.compactStep();
            } catch (Throwable t) {
                fail(t);
            }
        }
        if (state == ACTIVE && !Feature.TERRAIN.on()) {
            Log.info("Terrain: switched off, rebuilding sections for vanilla buffers");
            scheduleRestart();
        } else if (state == ACTIVE && layersChanged()) {
            // a mod changed the chunk layer list at run time (Veil does on resource reload): new tables, everything rebuilt
            Log.info("Terrain: chunk layers changed, rebuilding");
            scheduleRestart();
        } else if (state == ACTIVE && ee.vance.antimatter.api.ShaderBridge.terrainVertex() != appliedTv) {
            applyTerrainVertex();
        } else if (state == ACTIVE && !TO_MARK.isEmpty()) {
            markSome();
        } else if (state == VANILLA && Feature.TERRAIN.on() && !Guard.failed(Feature.TERRAIN)) {
            Log.info("Terrain: switched on, rebuilding sections into regions");
            scheduleRestart();
        }
    }

    /** Every 8th frame: pages that stayed empty go (no grows, no compaction: pages never move what they hold). */
    private static void maintain() {
        Pages.maintain();
    }

    public static void beginLayer(RenderType type, double x, double y, double z, Matrix4f frustum, Matrix4f proj,
                                  ObjectArrayList<RenderSection> list) {
        layerStart = System.nanoTime();
        int l = layerIndex(type);
        curLayer = l;
        curType = type;
        if (l < 0) {
            handling = false;
            return;
        }
        if (type == RenderType.solid()) {
            if (dataSince != 0) checkPackData(list);
            if (spans) {
                GPU_OPAQUE.begin();
                gpuOpaqueOpen = true;
            }
        } else if (type == RenderType.translucent()) {
            if (spans) {
                GPU_BLENDED.begin();
                gpuBlendedOpen = true;
            }
        }
        if (state == NOT_STARTED) {
            start();
        }
        handling = (state == ACTIVE || state == PENDING) && l < owned.length && owned[l];
        camX = x;
        camY = y;
        camZ = z;
        curFrustum = frustum;
        curProj = proj;
        curList = list;
    }

    private static int layerIndex(RenderType type) {
        RenderType[] types = layerTypes;
        if (types == null) {
            types = layerTypes = RenderType.chunkBufferLayers().toArray(new RenderType[0]);
        }
        for (int i = 0; i < types.length; i++) {
            if (types[i] == type) {
                return i;
            }
        }
        return -1;
    }

    /** Replaces vanilla's section iterator while this layer is drawn here. */
    public static ObjectListIterator<RenderSection> emptyIterator() {
        return EMPTY;
    }

    public static boolean handling() {
        return handling;
    }

    /** The solid pass restored both cutouts. Keep the ordinary path if the
     * program changed or another layer hook can draw with the program. */
    public static boolean cutoutRestored(ShaderInstance shader) {
        if (!handling || state != ACTIVE || restoreLayerProgram || !DistantSurface.retainedCutout(curType, frame))
            return false;
        var v = TerrainShaders.current(curLayer);
        return v != null && v.stockCutout && v.from == shader && TerrainShaders.fixedSafe(curLayer);
    }

    /** The copies of a shader host's program for a chunk layer, started ahead ({@code ShaderBridge.startTerrain}). */
    public static boolean startCopies(String vsh, String gsh, String fsh, boolean otherCamera, boolean onlyOutputs) {
        return Feature.TERRAIN.on() && TerrainShaders.start(vsh, gsh, fsh, otherCamera, onlyOutputs);
    }

    /** The copy of a pack's program for a chunk layer, made before the pack is drawn with ({@code ShaderBridge.makeTerrain}). */
    public static void makeCopies(ShaderInstance shader, RenderType layer, boolean otherCamera) {
        if (!Feature.TERRAIN.on() || state != ACTIVE || layerTypes == null) {
            return;
        }
        for (int l = 0; l < LAYERS; l++) {
            if (layerTypes[l] == layer) {
                if (owned[l]) {
                    TerrainShaders.ahead(l, shader, otherCamera);
                }
                return;
            }
        }
    }

    /** After vanilla applied the layer's shader: draw this layer from the region store. */
    public static void drawLayer() {
        if (!handling || state != ACTIVE) {
            return;
        }
        try {
            freeStale();
            ShaderInstance current = RenderSystem.getShader();
            TerrainShaders.Variant v = TerrainShaders.get(curLayer, current);
            if (mergeFaces && curLayer == solidIndex && (v == null || !v.tileRepeat || packStream
                    || ee.vance.antimatter.api.ShaderBridge.packActive() || !Feature.TERRAIN_TILES.on())) {
                // Never let a replacement shader interpret the tile coordinates as atlas UVs.
                if (v == null || !v.tileRepeat) Guard.disable(Feature.TERRAIN_TILES, "solid shader changed");
                scheduleRestart();
                return;
            }
            if ((format == FORMAT_FIXED && (v == null || !TerrainShaders.fixedSafe(curLayer)))
                    || (format != FORMAT_BLOCK && (v == null || !v.compactSafe) && !packStreamBound())) {
                Log.info("Terrain: layer shader changed and cannot take this vertex format, rebuilding");
                scheduleRestart(v != null);
                return;
            }
            long tb = System.nanoTime();
            ScreenRect.setup(curProj, curFrustum, camX, camY, camZ);
            if (curLayer == solidIndex) {
                buildOcclusion(v); // prepares the region offset table itself when a layer still needs it
            }
            // The solid pass builds every layer's commands before later layers select their shaders.
            // A replacement shader may only support region offsets. Use direct batches for this layer
            // instead of submitting page commands whose base instances the shader cannot read.
            boolean indirect = occlusionFrame() && Occlusion.compatible(curLayer, v);
            boolean byPage = indirect && Occlusion.layerByPage(curLayer);
            if (byPage && (v == null || v.inst == null)) {
                byPage = false;
                indirect = false;
            }
            if (v != null && !byPage) {
                prepareOffsets();
            }
            STATS.frameBuildNs += System.nanoTime() - tb;
            if (v != null && (byPage || offsetsOk)) {
                if (DistantSurface.skip(curType, indirect && !restoreLayerProgram && format == FORMAT_FIXED && !packStreamBound() && !mergeFaces, frame, storeVersion, curProj, camX, camY, camZ)) return;
                if (!indirect) DistantSurface.interrupt();
                drawMulti(v, indirect);
                DistantSurface.drawn(curType, frame, storeVersion, indirect && !Occlusion.listDrew);
                // A mod may issue its own draws in this layer. Its uniforms are locations in the original
                // program. The variant uses a different layout, even when the uniform names match.
                if (restoreLayerProgram && current != null) {
                    forgetApplied();
                    current.apply();
                }
            } else if (mergeFaces && curLayer == solidIndex) {
                Guard.disable(Feature.TERRAIN_TILES, "section offsets unavailable");
                scheduleRestart();
            } else if (current != null && current.CHUNK_OFFSET != null) {
                drawSingle(current);
            } else {
                giveLayerToVanilla(curLayer, "its shader has no plain ChunkOffset");
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    public static void endLayer() {
        int l = curLayer;
        if (l < 0) {
            return;
        }
        if (state == VANILLA && curList != null) {
            // instrumented vanilla: what vanilla drew (counted after the timed part)
            long t1 = System.nanoTime();
            STATS.frameCpuNs += t1 - layerStart;
            int n = 0;
            for (RenderSection s : curList) {
                if (!s.getCompiled().isEmpty(curType)) {
                    n++;
                }
            }
            STATS.frameDraws += n;
            STATS.frameSections += n;
        } else {
            STATS.frameCpuNs += System.nanoTime() - layerStart;
        }
        if (curType == RenderType.cutout() && gpuOpaqueOpen) {
            GPU_OPAQUE.end();
            gpuOpaqueOpen = false;
        } else if (curType == RenderType.tripwire() && gpuBlendedOpen) {
            GPU_BLENDED.end();
            gpuBlendedOpen = false;
        }
        handling = false;
        curList = null;
    }

    /** One draw per section, vanilla's shader and uniform: the reference path (and the fallback for unpatchable shaders). */
    private static void drawSingle(ShaderInstance shader) {
        Uniform u = shader != null ? shader.CHUNK_OFFSET : null;
        boolean reverse = Terrain.reverse[curLayer];
        ObjectArrayList<RenderSection> list = curList;
        int n = list.size();
        BufferUploader.invalidate();
        int l = curLayer;
        RenderType type = curType;
        Draws dr = Draws.get();
        for (int k = 0; k < n; k++) {
            RenderSection s = list.get(reverse ? n - 1 - k : k);
            if (s.getCompiled().isEmpty(type)) {
                continue;
            }
            SectionData d = ((TerrainSection) s).antimatter$terrain();
            if (d == null || d.region == null || d.vCount[l] == 0) {
                STATS.frameMissing++;
                continue;
            }
            dr.reset();
            BlockPos o = s.getOrigin();
            int e = emit(d, l, dr, o);
            if (e == 0) {
                continue;
            }
            if (u != null) {
                u.set((float) ((double) o.getX() - camX), (float) ((double) o.getY() - camY), (float) ((double) o.getZ() - camZ));
                u.upload();
            }
            boolean indexed = d.iStart[l] >= 0;
            d.page[l].bind(indexed, format, QuadIndex.id(), SecOffsets.id());
            GpuSafety.entries(dr, 0, e, d.page[l], indexed, "single draw");
            for (int i = 0; i < e; i++) {
                TerrainGl.drawBaseVertex(dr.count(i), dr.offset(i), dr.base(i));
                STATS.frameDraws++;
                STATS.layerDraws[l]++;
            }
            STATS.frameSections++;
        }
    }

    /** The variant whose program is current (null after anything else ran). */
    private static TerrainShaders.Variant applied;

    /** Makes a variant current with this layer's uniforms (fog, matrices, color modulator, samplers) and the offset table. */
    static void use(TerrainShaders.Variant v) {
        if (applied == v) {
            return;
        }
        if (!v.drawn) {
            // its first draw follows: llvmpipe (and drivers that build state variants at draw time) compile it there,
            // which the stall watch must not read as a hung GPU
            v.drawn = true;
            ee.vance.antimatter.probe.CompileWindow.programsMade();
        }
        ShaderInstance sh = v.shader;
        if (v.relativeOffsets) Occlusion.setOffset(sh.CHUNK_OFFSET);
        sh.setDefaultUniforms(VertexFormat.Mode.QUADS, curFrustum, curProj, Minecraft.getInstance().getWindow());
        sh.apply();
        if (v.mirror.length > 0) {
            TerrainGl.mirror(v.from.getId(), v.mirror, v.mirrorFrom);
        }
        ee.vance.antimatter.api.ShaderBridge.Host host = ee.vance.antimatter.api.ShaderBridge.host();
        if (host != null) {
            host.onUse(v.from, sh.getId()); // the shader host's own uniforms (Antimatter Shaders)
        }
        if (v.locOffsets >= 0) {
            TerrainGl.uniform1i(v.locOffsets, TerrainShaders.OFFSET_UNIT);
            Offsets.bind();
        }
        BufferUploader.invalidate();
        applied = v;
    }

    /** The region's camera offsets for the current program: base uniform (texture buffer) or a 4 KB block range. */
    static void bindRegion(TerrainShaders.Variant v, Region r) {
        if (v.locBase >= 0) {
            TerrainGl.uniform1i(v.locBase, r.base);
        } else {
            TerrainGl.uniformRange(TerrainShaders.OFFSET_BINDING, Offsets.buffer(), 16L * r.base, 4096);
        }
    }

    static void forgetApplied() {
        applied = null;
    }

    /** Unbinds the variant in use the way ShaderInstance does it (program 0, its textures), or vanilla's if none. */
    static void clearApplied() {
        if (applied != null) {
            applied.shader.clear();
        } else {
            ShaderInstance cur = RenderSystem.getShader();
            if (cur != null) {
                cur.clear();
            }
        }
        applied = null;
    }

    static RenderType typeOf(int layer) {
        return layerTypes == null || layer < 0 || layer >= layerTypes.length ? null : layerTypes[layer];
    }

    /** Variant for a batch kind (one vertex stream: the layer's own variant). */
    static TerrainShaders.Variant variant(TerrainShaders.Variant v, int kind) {
        return v;
    }

    private static void drawMulti(TerrainShaders.Variant v, boolean indirect) {
        applied = null;
        if (indirect) {
            // each batch applies its own variant (page batches the base instance one): no apply of the plain variant
            if (curLayer == solidIndex) {
                Occlusion.drawSolid(v, format, curProj, curFrustum);
            } else {
                Occlusion.drawLayer(curLayer, v, format);
            }
            return;
        }
        use(v);

        long tl = System.nanoTime();
        int l = curLayer;
        RenderType type = curType;
        boolean ordered = !orderFree[l];
        boolean reverse = Terrain.reverse[l];
        boolean query = queryFrame();
        ObjectArrayList<RenderSection> list = curList;
        int n = list.size();
        // The layer's list is a function of the visible list, the store and (blended layers with merging) the screen
        // rectangles; facing runs and query frames read the camera or this frame's occlusion, so they always build.
        boolean merge = Feature.TERRAIN_MERGE_BLENDED.on();
        boolean reusable = !query;
        long listKey = ee.vance.antimatter.frame.VisibleSections.stamp(list);
        int rectView = ordered && merge ? ScreenRect.view() : 0;
        if (LAYER_DRAWS[l] == null) {
            LAYER_DRAWS[l] = new Draws();
            LAYER_BATCHES[l] = new Batches();
        }
        Draws dr = LAYER_DRAWS[l];
        Batches b = LAYER_BATCHES[l];
        int version = storeVersion; // read before the build: a change while building makes the next frame build again
        if (reusable && listOk[l] && listVersion[l] == version && listKeys[l] == listKey && listRefs[l] == list
                && listMerge[l] == merge && listRect[l] == rectView) {
            STATS.frameSections += listSections[l];
            STATS.frameMissing += listMissing[l];
            STATS.listsReused++;
            if (b.size == 0) {
                return;
            }
            STATS.frameBuildNs += System.nanoTime() - tl;
            drawBatches(v, b, dr, ordered, true, true);
            return;
        }
        listOk[l] = false;
        long sectionsBefore = STATS.frameSections;
        long missingBefore = STATS.frameMissing;
        buildList(dr, b, l, type, ordered, reverse, query, list, true);
        if (reusable) {
            listOk[l] = true;
            listVersion[l] = version;
            listKeys[l] = listKey;
            listRefs[l] = list;
            listMerge[l] = merge;
            listRect[l] = rectView;
            listSections[l] = STATS.frameSections - sectionsBefore;
            listMissing[l] = STATS.frameMissing - missingBefore;
        }
        if (b.size == 0) {
            if (query && l == solidIndex) {
                QueryOcclusion.test(v, curProj, curFrustum);
            }
            return;
        }
        // stable counting sort by batch: per-batch contiguous runs, vanilla order inside each batch
        dr.groupBy(b);
        STATS.frameBuildNs += System.nanoTime() - tl;
        if (query && l == solidIndex) {
            // phase 1, the region queries against its depth, then the candidates under conditional rendering
            drawBatches(v, b, dr, false, true, false);
            QueryOcclusion.test(applied, curProj, curFrustum);
            drawBatches(v, b, dr, false, false, true);
        } else {
            drawBatches(v, b, dr, ordered, true, true);
        }
    }

    /**
     * Issues the batches in their order: phase 1 ({@code plain}) and/or occlusion candidates.
     */
    private static void drawBatches(TerrainShaders.Variant v, Batches b, Draws dr, boolean ordered, boolean plain, boolean candidates) {
        int quadId = QuadIndex.id();
        // draw-index offsets (terrain.drawId): one block per call, written once for the layer
        boolean byDraw = false;
        if (Feature.TERRAIN_DRAWID.on() && v.drawId != null) {
            if (useByDraw.length < b.size) {
                useByDraw = new boolean[b.size * 2];
            }
            for (int i = 0; i < b.size; i++) {
                int kind = b.kind[i];
                boolean cand = (kind & 2) != 0;
                TerrainShaders.Variant var = variant(v, kind);
                useByDraw[i] = (cand ? candidates : plain) && var != null && var.drawId != null && b.n[i] <= TerrainShaders.DRAW_ENTRIES;
            }
            byDraw = DrawOffsets.prepare(b, dr, useByDraw);
        }
        for (int pass = 0; pass < 1; pass++) {
            for (int i = 0; i < b.size; i++) {
                int kind = b.kind[i];
                boolean cand = (kind & 2) != 0;
                if (cand ? !candidates : !plain) {
                    continue;
                }
                TerrainShaders.Variant var = variant(v, kind);
                if (var == null) {
                    continue;
                }
                boolean d = byDraw && DrawOffsets.start[i] >= 0;
                if (d) {
                    var = var.drawId;
                }
                use(var);
                int q = cand ? QueryOcclusion.query(b.region[i], b.group[i]) : 0;
                if (d) {
                    TerrainGl.uniformRange(TerrainShaders.DRAW_BINDING, DrawOffsets.buffer(), DrawOffsets.start[i], TerrainShaders.DRAW_ENTRIES * 16L);
                } else {
                    bindRegion(var, b.region[i]);
                }
                b.page[i].bind((kind & 1) == 1, format, quadId, SecOffsets.id());
                GpuSafety.entries(dr, b.start[i], b.n[i], b.page[i], (kind & 1) == 1, "multi-draw");
                if (q != 0) {
                    TerrainGl.conditionalBegin(q);
                }
                TerrainGl.multiDrawBaseVertex(dr.countAddr(b.start[i]), dr.offsetAddr(b.start[i]), b.n[i], dr.baseAddr(b.start[i]));
                if (q != 0) {
                    TerrainGl.conditionalEnd();
                }
                STATS.frameDraws++;
                STATS.layerDraws[curLayer]++;
            }
        }
    }

    /** The draw range of one section in one layer (its own indices, or the shared sequential quad indices). */
    static int emit(SectionData d, int l, Draws dr, BlockPos o) {
        dr.curTex = d.region == null ? 0 : d.region.base + d.slot;
        if (d.iStart[l] >= 0) {
            dr.add(Math.min(d.iCount[l], d.iValid[l]), (long) d.iStart[l] * 4, d.vStart[l]);
        } else {
            dr.add(d.iCount[l], 0L, d.vStart[l]);
        }
        return 1;
    }

    /** Distance (blocks) the eye must be behind a plane before its quads are skipped (plus 0.04% of the distance). */
    static final double FACING_MARGIN = 1.0 / 32;

    private static boolean eyeExact;

    /** The eye handed to this frame's occlusion build is the projection's own center (facing decisions may use it). */
    static boolean eyeExact() {
        return eyeExact;
    }

    private static long occlusionFrame = -1;
    /** Camera speed (blocks per second) above which the occlusion test is skipped. */
    private static final double FAST_SPEED = 7.0;
    private static double speedX = Double.NaN;
    private static double speedY;
    private static double speedZ;
    private static long speedNs;
    private static double speed;
    /** The camera moved faster than FAST_SPEED over the last quarter second (the occlusion gate does not sample then). */
    static boolean movingFast;

    /** Camera speed in blocks per second (quarter second windows). */
    static double speed() {
        return speed;
    }

    /**
     * A page arena finished its compaction copies: every section start inside it moves to its packed place (then the
     * arena switches buffers). Lists, commands and vertex arrays are rebuilt from the new starts.
     */
    static void relocate(Pages.Page pg, Arena a) {
        boolean vertices = a == pg.vertices;
        for (Region r : REGIONS.values()) {
            for (SectionData d : r.members) {
                if (d == null) {
                    continue;
                }
                boolean hit = false;
                for (int l = 0; l < LAYERS; l++) {
                    if (d.page[l] != pg) {
                        continue;
                    }
                    if (vertices) {
                        if (d.vCount[l] > 0) {
                            d.vStart[l] = a.remap(d.vStart[l]);
                            hit = true;
                        }
                    } else {
                        if (d.iStart[l] >= 0 && d.iCap[l] > 0) {
                            d.iStart[l] = a.remap(d.iStart[l]);
                            hit = true;
                        }
                        if (d.skipMask[l] >= 0 && d.skipCap[l] > 0) {
                            d.skipStart[l] = a.remap(d.skipStart[l]);
                            hit = true;
                        }
                    }
                }
                if (hit) {
                    Occlusion.sectionChanged(d);
                }
            }
        }
        Occlusion.gatherChanged();
        storeChanged();
    }

    /** Camera speed over windows of at least a quarter second (teleports count as fast for one window). */
    private static void trackSpeed() {
        long now = System.nanoTime();
        if (Double.isNaN(speedX)) {
            speedX = camX;
            speedY = camY;
            speedZ = camZ;
            speedNs = now;
            return;
        }
        long dt = now - speedNs;
        if (dt < 250_000_000L) {
            return;
        }
        double dx = camX - speedX;
        double dy = camY - speedY;
        double dz = camZ - speedZ;
        speed = Math.sqrt(dx * dx + dy * dy + dz * dz) / (dt / 1e9);
        movingFast = speed > FAST_SPEED;
        speedX = camX;
        speedY = camY;
        speedZ = camZ;
        speedNs = now;
    }

    /** At the solid layer: commands for every layer of this frame, if occlusion can run (all layers multi-draw). */
    private static void buildOcclusion(TerrainShaders.Variant solid) {
        occlusionFrame = -1;
        queryFrame = -1;
        trackSpeed();
        // fast travel (flying, riding): sections keep arriving and hints go stale, and with an RTX 4060 the test cost
        // 2.6%
        // FPS and 20% of the 1% low while flying (won 5% standing); both ways draw the same pixels
        boolean test = Feature.TERRAIN_OCCLUSION.on() && OcclusionGate.allowed() && !movingFast
                && !DistantSurface.preferReuse(frame);
        boolean gl43 = Occlusion.supported();
        // the GL 4.3 box test always draws indirectly (it writes the instance counts); without the test, indirect
        // draws only when terrain.indirect asks for them
        // hardware GL 4.3: the page path (one indirect multi-draw per layer, face skip) also when the box test is off;
        // a software rasterizer reads indirect commands on the CPU and keeps client-side multi-draws without the test
        boolean indirect = gl43 && (test || Feature.TERRAIN_INDIRECT.on()
                || Feature.TERRAIN_PAGE_DRAWS.on() && !TerrainGl.softwareRenderer());
        if (solid == null || !(indirect || test && QueryOcclusion.supported())) {
            return;
        }
        boolean allByPage = indirect;
        for (int l = 0; l < LAYERS; l++) {
            if (owned[l] && !TerrainShaders.has(l)) {
                return; // a layer draws section by section (or has not drawn yet): no occlusion this frame
            }
            if (owned[l] && !Occlusion.pageBatches(l)) {
                allByPage = false;
            }
        }
        if (!allByPage) {
            prepareOffsets(); // region batches read the region offset table
            if (!offsetsOk) {
                return;
            }
        }
        // the eye is the projection's own center (bobbing and other camera effects move it off the camera position)
        double ex = camX;
        double ey = camY;
        double ez = camZ;
        eyeExact = false;
        double[] e = Eye.center(curProj, curFrustum);
        if (e == null) {
            if (!indirect) {
                return;
            }
            // no exact eye (a mirrored or unusual projection): no box test and no face skip, still indirect draws
            test = false;
        } else {
            eyeExact = true;
            ex = camX + e[0];
            ey = camY + e[1];
            ez = camZ + e[2];
        }
        if (indirect) {
            if (Occlusion.build(curList, layerTypes, camX, camY, camZ, ex, ey, ez, test)) {
                occlusionFrame = frame;
            }
        } else if (QueryOcclusion.build(curList, frame, camX, camY, camZ, ex, ey, ez)) {
            queryFrame = frame;
        }
    }

    private static long queryFrame = -1;

    /** One layer's draw entries and batches from the visible list (counted into this frame's stats when {@code count}). */
    private static void buildList(Draws dr, Batches b, int l, RenderType type, boolean ordered, boolean reverse, boolean query,
                                  ObjectArrayList<RenderSection> list, boolean count) {
        long st = ++stamp;
        int n = list.size();
        dr.reset();
        b.reset();
        for (int k = 0; k < n; k++) {
            RenderSection s = list.get(reverse ? n - 1 - k : k);
            if (s.getCompiled().isEmpty(type)) {
                continue;
            }
            SectionData d = ((TerrainSection) s).antimatter$terrain();
            if (d == null || d.region == null || d.vCount[l] == 0) {
                if (count) {
                    STATS.frameMissing++;
                }
                continue;
            }
            Region.Layer rl = d.region.layers[l];
            Pages.Page pg = d.page[l];
            int kind = (d.iStart[l] >= 0 ? 1 : 0) | (query && QueryOcclusion.candidate(d) ? 2 : 0);
            int at = dr.size;
            int e = emit(d, l, dr, s.getOrigin());
            if (e == 0) {
                continue;
            }
            if (count) {
                STATS.frameSections++;
            }
            int batch;
            if (ordered) {
                batch = b.placeOrdered(pg, d.region, kind, (kind & 2) != 0 ? QueryOcclusion.octant(d.slot) : 0, at,
                        Feature.TERRAIN_MERGE_BLENDED.on() ? ScreenRect.of(d, l, s.getOrigin()) : null);
            } else {
                if (rl.mark != st) {
                    rl.mark = st;
                    java.util.Arrays.fill(rl.count, -1);
                }
                int oct = (kind & 2) != 0 ? QueryOcclusion.octant(d.slot) : 0;
                int key = (kind & 2) != 0 ? 8 + oct * 8 + kind : kind;
                batch = rl.count[key];
                if (batch < 0 || batch >= b.size || b.page[batch] != pg || b.region[batch] != d.region) {
                    // a region with sections in more than one page gets a batch per page (vanilla order inside each)
                    batch = b.add(pg, d.region, kind, at);
                    b.group[batch] = oct;
                    rl.count[key] = batch;
                }
            }
            b.n[batch] += e;
            for (int i = 0; i < e; i++) {
                dr.batch(at + i, batch);
            }
        }
    }

    private static final Draws[] LAYER_DRAWS = new Draws[LAYERS];
    private static final Batches[] LAYER_BATCHES = new Batches[LAYERS];
    private static final boolean[] listOk = new boolean[LAYERS];
    private static final int[] listVersion = new int[LAYERS];
    private static final long[] listKeys = new long[LAYERS];
    private static final Object[] listRefs = new Object[LAYERS];
    private static final boolean[] listMerge = new boolean[LAYERS];
    private static final int[] listRect = new int[LAYERS];
    private static final long[] listSections = new long[LAYERS];
    private static final long[] listMissing = new long[LAYERS];

    private static boolean occlusionFrame() {
        return occlusionFrame == frame && Occlusion.builtFrame == frame;
    }

    private static boolean queryFrame() {
        return queryFrame == frame && QueryOcclusion.builtFrame == frame;
    }

    // ---------------------------------------------------------------- camera offsets per section

    private static final List<Region> TOUCHED = new ArrayList<>();

    /**
     * Fog culling candidates, sampled every 32nd frame: sections whose nearest point is beyond the fog end (vanilla's
     * fog distance, sphere or cylinder), so every fragment they draw is pure fog color. Not culled: they still cover
     * the sky, whose color differs; this only measures how much a fog cull could save.
     */
    private static void countFogged(ObjectArrayList<RenderSection> list) {
        float end = RenderSystem.getShaderFogEnd();
        boolean sphere = RenderSystem.getShaderFogShape() == com.mojang.blaze3d.shaders.FogShape.SPHERE;
        int fogged = 0;
        int n = list.size();
        for (int k = 0; k < n; k++) {
            RenderSection sec = list.get(k);
            SectionData d = ((TerrainSection) sec).antimatter$terrain();
            BlockPos o = sec.getOrigin();
            float[] b = d == null ? null : d.unionBounds();
            double x0 = o.getX() + (b == null ? -1 : b[0]), y0 = o.getY() + (b == null ? -1 : b[1]), z0 = o.getZ() + (b == null ? -1 : b[2]);
            double x1 = o.getX() + (b == null ? 17 : b[3]), y1 = o.getY() + (b == null ? 17 : b[4]), z1 = o.getZ() + (b == null ? 17 : b[5]);
            double dx = Math.max(0, Math.max(x0 - camX, camX - x1));
            double dy = Math.max(0, Math.max(y0 - camY, camY - y1));
            double dz = Math.max(0, Math.max(z0 - camZ, camZ - z1));
            double dist = sphere ? Math.sqrt(dx * dx + dy * dy + dz * dz) : Math.max(Math.sqrt(dx * dx + dz * dz), dy);
            if (dist >= end) {
                fogged++;
            }
        }
        STATS.fogSamples++;
        STATS.foggedSections += fogged;
        STATS.fogListSections += n;
    }

    private static void prepareOffsets() {
        ObjectArrayList<RenderSection> list = curList;
        if (offsetsFrame == frame && offX == camX && offY == camY && offZ == camZ && offSize == list.size()) {
            return;
        }
        // A later frame with the same camera, the same visible list (same object and stamp) and no store change
        // (sections, regions, slots, restarts: storeVersion) computes the same region bases and the same table: the
        // table uploaded then is still the buffer's content and the staging copy, so both passes and the upload are
        // skipped. A base this pass moves calls storeChanged, so the frame after a move computes once more.
        long stampNow = ee.vance.antimatter.frame.VisibleSections.stamp(list);
        boolean ubo = Feature.TERRAIN_UBO.on();
        int version = storeVersion;
        if (offSize >= 0 && offX == camX && offY == camY && offZ == camZ && offSize == list.size()
                && list == offList && stampNow == offStamp && version == offVersion && ubo == offUbo) {
            offsetsFrame = frame;
            offsetsKept++;
            return;
        }
        offList = list;
        offStamp = stampNow;
        offVersion = version;
        offUbo = ubo;
        offsetsFrame = frame;
        offX = camX;
        offY = camY;
        offZ = camZ;
        offSize = list.size();
        long st = nextStamp();
        TOUCHED.clear();
        int n = list.size();
        for (int k = 0; k < n; k++) {
            SectionData d = ((TerrainSection) list.get(k)).antimatter$terrain();
            if (d == null || d.region == null) {
                continue;
            }
            Region r = d.region;
            if (r.frameMark != st) {
                r.frameMark = st;
                r.minSlot = 256;
                r.maxSlot = -1;
                TOUCHED.add(r);
            }
            if (d.slot < r.minSlot) {
                r.minSlot = d.slot;
            }
            if (d.slot > r.maxSlot) {
                r.maxSlot = d.slot;
            }
        }
        if ((frame & 31) == 0 && ee.vance.antimatter.probe.Watch.on()) {
            countFogged(list); // statistics only
        }
        int cursor = 0;
        for (Region r : TOUCHED) {
            if (ubo) {
                if (r.base != cursor) {
                    storeChanged();
                }
                r.base = cursor; // a whole 256 entry block per region, bound as a 4 KB range
                cursor += 256;
            } else {
                if (r.base != cursor - r.minSlot) {
                    storeChanged();
                }
                r.base = cursor - r.minSlot;
                cursor += r.maxSlot - r.minSlot + 1;
            }
        }
        offsetsOk = cursor > 0 && (ubo || cursor <= Offsets.maxTexels());
        if (!offsetsOk) {
            return;
        }
        long a = Offsets.staging(cursor);
        for (int k = 0; k < n; k++) {
            RenderSection s = list.get(k);
            SectionData d = ((TerrainSection) s).antimatter$terrain();
            if (d == null || d.region == null) {
                continue;
            }
            BlockPos o = s.getOrigin();
            long p = a + 16L * (d.region.base + d.slot);
            // exactly vanilla's ChunkOffset values: (float) (origin - camera) in double
            MemoryUtil.memPutFloat(p, (float) ((double) o.getX() - camX));
            MemoryUtil.memPutFloat(p + 4, (float) ((double) o.getY() - camY));
            MemoryUtil.memPutFloat(p + 8, (float) ((double) o.getZ() - camZ));
            MemoryUtil.memPutFloat(p + 12, 0f);
        }
        Offsets.upload(cursor);
    }

    // ---------------------------------------------------------------- helpers

    static int format() {
        return format;
    }

    /** The store keeps the pack stream (a shader pack is selected): the mesher may write layer-move copies. */
    public static boolean extActive() {
        return state == ACTIVE && packStream;
    }

    /**
     * The host's terrain vertex changed (a pack selected, none, or another pack's block ids). No restart: the pack stream
     * comes or goes beside the base stream, which stays as it is; when the pack's data changed, every section is marked
     * for a rebuild and keeps drawing its current mesh until the new one arrives (the stream's data is read only while
     * the pack draws).
     */
    private static void applyTerrainVertex() {
        ee.vance.antimatter.api.ShaderBridge.TerrainVertex tv = ee.vance.antimatter.api.ShaderBridge.terrainVertex();
        ee.vance.antimatter.api.ShaderBridge.TerrainVertex was = appliedTv;
        // a pack the base cannot stay fixed point for restarts the store; so does the first packed one after a pack that
        // made it float (a fast pipeline pack, say), to get the fixed point base back
        if (tv != null && (mergeFaces || format == FORMAT_FIXED && !fixedWithPack(tv)
                || format == FORMAT_COMPACT && was != null && !fixedWithPack(was) && fixedWithPack(tv) && !floatPositions)) {
            scheduleRestart();
            return;
        }
        // no pack's data any more (the add-on drops it on the way into a world with shaders off): start again as without
        // the add-on, because only that joins equal faces
        if (tv == null && was != null && !mergeFaces && Feature.TERRAIN_TILES.on()) {
            scheduleRestart();
            return;
        }
        appliedTv = tv;
        boolean want = extWanted();
        ExtVertex.Layout[] layouts = layoutsFor(tv);
        boolean sameLayouts = java.util.Arrays.equals(layouts, sideLayouts);
        boolean sameData = was != null && tv != null && java.util.Arrays.equals(was.blockIds(), tv.blockIds()) && sameLayouts;
        if (want != packStream || want && !sameLayouts) {
            packStream = want;
            sideLayouts = layouts;
            Pages.setSide(want ? layouts : null);
            storeChanged();
            sideChangedFrame = frame;
            TerrainGl.fenceDelete(sideFence);
            sideFence = packStream ? TerrainGl.fence() : 0L;
        }
        int marked = 0;
        dataSince = dataMissing = want && !sameData ? System.nanoTime() : 0;
        TO_MARK.clear();
        markNext = 0;
        if (want && !sameData) {
            for (Region r : REGIONS.values()) {
                for (int slot = 0; slot < 256; slot++) {
                    if (r.members[slot] != null) {
                        TO_MARK.add(BlockPos.asLong(r.rx * Region.SX + (slot & 7), r.ry * Region.SY + (slot >> 6 & 3), r.rz * Region.SZ + (slot >> 3 & 7)));
                        marked++;
                    }
                }
            }
            BlockPos at = Minecraft.getInstance().gameRenderer.getMainCamera().getBlockPosition();
            int x = at.getX() >> 4, y = at.getY() >> 4, z = at.getZ() >> 4;
            TO_MARK.sort((a, b) -> Long.compare(away(a, x, y, z), away(b, x, y, z)));
        }
        Log.info("Terrain: shader pack stream " + (want ? "on (" + sideDesc(layouts) + " beside the base " + stride + ")" : "off")
                + (marked > 0 ? ", " + marked + " sections rebuilt in the background" : ", nothing rebuilt"));
    }

    /** Sections that are still to be marked after a change of the pack's data, the nearest first: all in one frame were 45 ms for 640 of them, only to hand out the work. */
    private static final it.unimi.dsi.fastutil.longs.LongArrayList TO_MARK = new it.unimi.dsi.fastutil.longs.LongArrayList();
    private static int markNext;

    private static long away(long s, int x, int y, int z) {
        long dx = BlockPos.getX(s) - x, dy = BlockPos.getY(s) - y, dz = BlockPos.getZ(s) - z;
        return dx * dx + dy * dy + dz * dz;
    }

    /** Some of them, once a frame: at 60 frames a second a view distance of 12 is through in about a second. */
    private static void markSome() {
        var lr = Minecraft.getInstance().levelRenderer;
        for (int end = Math.min(TO_MARK.size(), markNext + 24); markNext < end; markNext++) {
            long s = TO_MARK.getLong(markNext);
            lr.setSectionDirty(BlockPos.getX(s), BlockPos.getY(s), BlockPos.getZ(s));
        }
        if (markNext >= TO_MARK.size()) {
            TO_MARK.clear();
            markNext = 0;
        }
    }

    /** When the pack's data last changed, 0 once every section in view has it, and when one without it was last seen. */
    private static long dataSince, dataMissing;
    private static int dataFrames;

    /**
     * After a change of pack: counts the sections in view that were built without its data or with another pack's, and says once when the last of them
     * is gone. In those a pack takes grass and leaves for plain blocks. If some stay, a way of building sections does not know about the pack.
     */
    private static void checkPackData(ObjectArrayList<RenderSection> list) {
        if ((++dataFrames & 7) != 0) return;
        int old = 0, all = 0, layers = 0;
        for (RenderSection s : list) {
            SectionData d = ((TerrainSection) s).antimatter$terrain();
            if (d == null || d.region == null) continue;
            all++;
            boolean has = true;
            for (int l = 0; l < d.sideData.length; l++) {
                if (d.vCount[l] > 0 && d.sideData[l] != appliedTv) {
                    has = false;
                    layers |= 1 << l;
                }
            }
            if (!has) old++;
        }
        long now = System.nanoTime();
        if (all == 0 || old > 0) dataMissing = now;
        if (now - dataMissing > 3_000_000_000L) { // new ones keep coming while a world loads
            Log.info("Terrain: all " + all + " sections in view have the pack's data, the last one " + (dataMissing - dataSince) / 1_000_000 + " ms after it came");
            dataSince = 0;
        } else if (old > 0 && now - dataSince > 30_000_000_000L) {
            Log.warn("Terrain: " + old + " of " + all + " sections in view are still without this pack's data after 30 s (layers "
                    + Integer.toBinaryString(layers) + "), plants may be dark there");
            dataSince = 0;
        }
    }

    /** The frame the pack stream's layout last changed (new, empty stream buffers on every page). */
    static long sideChangedFrame = Long.MIN_VALUE / 2;
    /** GPU fence after the new stream buffers were created and cleared, 0 once it has passed. */
    static long sideFence;

    /**
     * The pack stream buffers made at the last layout change are cleared on the GPU and ready to be read. Another
     * camera's pass (a shader pack's shadow map) read them in the frames right after a pack switch, before that, and the
     * NVIDIA driver crashed in glMultiDrawElementsBaseVertex (an access violation, 0xC0000005 on Windows) in about half
     * of the switches to Complementary; with this wait it never did. That pass leaves the terrain out of those few frames.
     */
    static boolean sideReady() {
        if (sideFence == 0L) return true;
        if (frame - sideChangedFrame < SIDE_MIN_FRAMES || !TerrainGl.fenceDone(sideFence)) return false;
        TerrainGl.fenceDelete(sideFence);
        sideFence = 0L;
        return true;
    }

    static final int SIDE_MIN_FRAMES = 3;

    /** A pack stream exists and the pack draws now: page vertex arrays read UV2, Normal and the pack's data from it. */
    static boolean packStreamBound() {
        return packStream && ee.vance.antimatter.api.ShaderBridge.packActive();
    }

    /**
     * A shader pack is selected (on or off with K alike): its data (Normal, exact UV2, block ids, mid UV, tangent, mid
     * block, its own vertex colour) lives in the pack stream beside vanilla's vertices, which stay as they are.
     */
    static boolean extWanted() {
        return ee.vance.antimatter.api.ShaderBridge.terrainVertex() != null;
    }

    static long frame() {
        return frame;
    }

    public static boolean active() {
        return state == ACTIVE;
    }

    private static long bindsSkipped;

    private static final class UploadHooks {
        static final boolean CLEAR = check();

        private static boolean check() {
            try {
                return ForeignPatches.unmodifiedByOthers(net.minecraft.client.renderer.chunk.SectionRenderDispatcher.class)
                        && ForeignPatches.unmodifiedByOthers(VertexBuffer.class)
                        && ForeignPatches.unmodifiedByOthers(com.mojang.blaze3d.platform.GlStateManager.class);
            } catch (Throwable unavailable) {
                return false;
            }
        }
    }

    /** Region uploads only touch copy buffers. Preserve bind's other effects, including queued sprites. */
    public static boolean skipUploadBind(VertexBuffer buffer) {
        if (!active() || packStream || ee.vance.antimatter.replay.Taint.on || buffer.getClass() != VertexBuffer.class
                || !(buffer instanceof TerrainBuffer target) || target.antimatter$owner() == null
                || !UploadHooks.CLEAR) return false;
        ee.vance.antimatter.hud.SpriteBatch.flush();
        if (!active() || !ownsUploads(target.antimatter$layer())) return false;
        BufferUploader.invalidate();
        bindsSkipped++;
        return true;
    }

    static RenderType layerType(int l) {
        return layerTypes[l];
    }

    static int regionCount() {
        return REGIONS.size();
    }

    /** Every region of the store (ShadowDraw walks them for its own list). */
    static Iterable<Region> regions() {
        return REGIONS.values();
    }

    /** The region with this key, null when the store has none (ShadowDraw patches its list region by region). */
    static Region region(long key) {
        return REGIONS.get(key);
    }

    static long usedBytes() {
        return Pages.usedBytes();
    }

    static String stateName() {
        return switch (state) {
            case ACTIVE -> "regions";
            case VANILLA -> "vanilla";
            case PENDING -> "rebuilding";
            default -> "not started";
        };
    }

    /** Base bytes per vertex the store used with a pack stream before compact pack vertices (28 or 32; for counters). */
    private static int compactWithoutPackStride() {
        return legacyPackBase;
    }

    /** 28 when the regular layer shaders allowed compact vertices with a pack stream at the start, else 32. */
    private static int legacyPackBase = 32;

    /** Bytes per vertex of a store format. */
    static int strideOf(int format) {
        return format == FORMAT_FIXED ? 24 : format == FORMAT_COMPACT ? 28 : 32;
    }

    static double gpuOpaqueMs() {
        return GPU_OPAQUE.avgNs() / 1e6;
    }

    static double gpuBlendedMs() {
        return GPU_BLENDED.avgNs() / 1e6;
    }

    /**
     * Offsets of tested sections relative to the camera or a nearby integral origin,
     * read as an instanced attribute: an indirect command's base instance is its section's index, so one multi-draw
     * can hold sections of every region. The buffer always holds at least one entry (draws without base instance read
     * entry 0 of an attribute their shader ignores).
     */
    static final class SecOffsets {
        private static int id;
        private static long mem;
        private static int cap;

        static int id() {
            return id;
        }

        /** GL 4.3 only (the indirect path is the only reader). */
        static void init() {
            if (id == 0 && TerrainGl.indirectAndStorage()) {
                ensure(1);
                MemoryUtil.memSet(mem, 0, 16);
                id = TerrainGl.bufCreate();
                TerrainGl.bufData(id, 16, mem, TerrainGl.STREAM);
            }
        }

        static void ensure(int n) {
            if (n > cap) {
                int c = Math.max(n * 2, 1024);
                mem = MemoryUtil.nmemRealloc(mem, 16L * c);
                cap = c;
            }
        }

        static void put(int i, float x, float y, float z) {
            long p = mem + 16L * i;
            MemoryUtil.memPutFloat(p, x);
            MemoryUtil.memPutFloat(p + 4, y);
            MemoryUtil.memPutFloat(p + 8, z);
            MemoryUtil.memPutFloat(p + 12, 0f);
        }

        static void upload(int n) {
            if (id != 0) {
                TerrainGl.bufData(id, 16L * Math.max(1, n), mem, TerrainGl.STREAM);
            }
        }

        static void delete() {
            if (id != 0) {
                TerrainGl.bufDelete(id);
                id = 0;
            }
        }
    }

    /** Shared sequential quad index buffer (0 1 2 2 3 0, vanilla's order), uint32, one buffer id for the session. */
    static final class QuadIndex {
        private static int id;
        private static int quads;

        static int id() {
            return id;
        }

        /** Quads the shared pattern covers (6 indices each). */
        static int quads() {
            return quads;
        }

        static void ensure(int need) {
            if (need <= quads) {
                return;
            }
            int q = Math.max(Math.max(need, quads * 2), 16384);
            ByteBuffer buf = MemoryUtil.memAlloc(q * 24);
            try {
                long a = MemoryUtil.memAddress(buf);
                for (int i = 0; i < q; i++) {
                    int v = i * 4;
                    long p = a + i * 24L;
                    MemoryUtil.memPutInt(p, v);
                    MemoryUtil.memPutInt(p + 4, v + 1);
                    MemoryUtil.memPutInt(p + 8, v + 2);
                    MemoryUtil.memPutInt(p + 12, v + 2);
                    MemoryUtil.memPutInt(p + 16, v + 3);
                    MemoryUtil.memPutInt(p + 20, v);
                }
                if (id == 0) {
                    id = TerrainGl.bufCreate();
                }
                TerrainGl.bufData(id, buf, TerrainGl.STATIC);
                quads = q;
            } finally {
                MemoryUtil.memFree(buf);
            }
        }

        static void delete() {
            if (id != 0) {
                TerrainGl.bufDelete(id);
                id = 0;
                quads = 0;
            }
        }
    }

    /** Per-frame section offsets in a texture buffer (RGBA32F), bound on unit 15 for the vertex shader. */
    static final class Offsets {
        private static int buffer;
        private static int texture;
        private static ByteBuffer staging;
        private static int maxTexels = -1;
        private static boolean attached;

        static int buffer() {
            return buffer;
        }

        static int maxTexels() {
            if (maxTexels < 0) {
                maxTexels = TerrainGl.maxTextureBufferTexels();
            }
            return maxTexels;
        }

        static long staging(int texels) {
            int need = texels * 16;
            if (staging == null || staging.capacity() < need) {
                if (staging != null) {
                    MemoryUtil.memFree(staging);
                }
                staging = MemoryUtil.memAlloc(Math.max(need + (need >> 1), 1 << 16));
            }
            return MemoryUtil.memAddress(staging);
        }

        static void upload(int texels) {
            if (buffer == 0) {
                buffer = TerrainGl.bufCreate();
                texture = TerrainGl.textureCreate();
            }
            TerrainGl.bufData(buffer, texels * 16L, MemoryUtil.memAddress(staging), TerrainGl.STREAM);
            if (!attached) {
                TerrainGl.textureBufferBind(TerrainShaders.OFFSET_UNIT, texture, buffer);
                attached = true;
            }
        }

        static void bind() {
            TerrainGl.textureBufferBind(TerrainShaders.OFFSET_UNIT, texture, 0);
        }

        /** This frame's offsets as written for the table (vec4 per texel, index region base + slot). */
        static long addr() {
            return MemoryUtil.memAddress(staging);
        }

        static void delete() {
            if (buffer != 0) {
                TerrainGl.bufDelete(buffer);
                TerrainGl.textureDelete(texture);
                buffer = 0;
                texture = 0;
                attached = false;
            }
            offSize = -1;
            offsetsFrame = -1;
        }
    }

    /**
     * Per-call offsets for draw-index shaders (terrain.drawId): before a layer draws, every call's entries get their
     * section's offset (the same floats as the slot table) in call order, each call's block aligned for binding.
     */
    static final class DrawOffsets {
        private static int buffer;
        private static ByteBuffer staging;
        static int[] start = new int[256];

        static int buffer() {
            return buffer;
        }

        /** Writes the blocks of the batches marked in {@code use}; returns false when there is nothing to draw this way. */
        static boolean prepare(Batches b, Draws dr, boolean[] use) {
            int align = TerrainGl.uboAlignment();
            if (start.length < b.size) {
                start = new int[b.size * 2];
            }
            int pos = 0;
            for (int i = 0; i < b.size; i++) {
                if (!use[i]) {
                    start[i] = -1;
                    continue;
                }
                start[i] = pos;
                pos += (b.n[i] * 16 + align - 1) / align * align;
            }
            if (pos == 0) {
                return false;
            }
            int bytes = pos + TerrainShaders.DRAW_ENTRIES * 16; // every bound range is a whole block
            if (staging == null || staging.capacity() < bytes) {
                if (staging != null) {
                    MemoryUtil.memFree(staging);
                }
                staging = MemoryUtil.memAlloc(bytes + (bytes >> 1));
            }
            long a = MemoryUtil.memAddress(staging);
            long src = Offsets.addr();
            for (int i = 0; i < b.size; i++) {
                if (start[i] < 0) {
                    continue;
                }
                long to = a + start[i];
                for (int k = 0; k < b.n[i]; k++) {
                    MemoryUtil.memCopy(src + 16L * dr.tex(b.start[i] + k), to + 16L * k, 16);
                }
            }
            if (buffer == 0) {
                buffer = TerrainGl.bufCreate();
            }
            TerrainGl.bufData(buffer, bytes, a, TerrainGl.STREAM);
            return true;
        }

        static void delete() {
            if (buffer != 0) {
                TerrainGl.bufDelete(buffer);
                buffer = 0;
            }
        }
    }

    private static boolean[] useByDraw = new boolean[256];

    /** Batches of one frame and layer: one multi-draw each. */
    /**
     * Batches of one frame and layer: one multi-draw each. Blended layers keep vanilla's order through
     * {@link #placeOrdered}: a section may join an earlier batch of its region only if no batch after that one
     * covers any of its pixels (conservative screen rectangles), so every pair of draws that can touch the same
     * pixel stays in vanilla's order and only draws on disjoint pixels trade places (which changes nothing).
     */
    static final class Batches {
        private static final Batches INSTANCE = new Batches();
        Pages.Page[] page = new Pages.Page[256];
        Region[] region = new Region[256];
        int[] kind = new int[256];
        int[] start = new int[256];
        int[] n = new int[256];
        /** GL 3.3 occlusion: octant of a candidate batch. */
        int[] group = new int[256];
        /** Union of the screen rectangles of each batch (NDC x0, y0, x1, y1), x0 = NaN for the whole screen. */
        float[] rect = new float[256 * 4];
        int size;

        Batches() {
        }

        void reset() {
            size = 0;
        }

        int add(Pages.Page pg, Region r, int k, int at) {
            if (size == page.length) {
                int c = size * 2;
                page = java.util.Arrays.copyOf(page, c);
                region = java.util.Arrays.copyOf(region, c);
                kind = java.util.Arrays.copyOf(kind, c);
                start = java.util.Arrays.copyOf(start, c);
                n = java.util.Arrays.copyOf(n, c);
                group = java.util.Arrays.copyOf(group, c);
                rect = java.util.Arrays.copyOf(rect, c * 4);
            }
            page[size] = pg;
            region[size] = r;
            kind[size] = k;
            start[size] = at;
            n[size] = 0;
            group[size] = 0;
            rect[size * 4] = Float.POSITIVE_INFINITY; // empty
            return size++;
        }

        /** Batch for the next section of a blended layer (see class comment). {@code r} null = covers the whole screen. */
        int placeOrdered(Pages.Page pg, Region reg, int k, int g, int at, float[] r) {
            int target = -1;
            for (int i = size - 1; i >= 0; i--) {
                if (page[i] == pg && (reg == null || region[i] == reg) && kind[i] == k && group[i] == g) {
                    target = i;
                    break;
                }
                if (overlaps(i, r)) {
                    break;
                }
            }
            if (target < 0) {
                target = add(pg, reg, k, at);
                group[target] = g;
            }
            union(target, r);
            return target;
        }

        private boolean overlaps(int i, float[] r) {
            float x0 = rect[i * 4];
            if (x0 == Float.POSITIVE_INFINITY) {
                return false; // empty batch
            }
            if (r == null || Float.isNaN(x0)) {
                return true;
            }
            return !(r[2] < x0 || r[0] > rect[i * 4 + 2] || r[3] < rect[i * 4 + 1] || r[1] > rect[i * 4 + 3]);
        }

        private void union(int i, float[] r) {
            int o = i * 4;
            if (Float.isNaN(rect[o])) {
                return;
            }
            if (r == null) {
                rect[o] = Float.NaN;
                return;
            }
            if (rect[o] == Float.POSITIVE_INFINITY) {
                rect[o] = r[0];
                rect[o + 1] = r[1];
                rect[o + 2] = r[2];
                rect[o + 3] = r[3];
                return;
            }
            rect[o] = Math.min(rect[o], r[0]);
            rect[o + 1] = Math.min(rect[o + 1], r[1]);
            rect[o + 2] = Math.max(rect[o + 2], r[2]);
            rect[o + 3] = Math.max(rect[o + 3], r[3]);
        }
    }

    /** Per-draw arrays in native memory (counts, byte offsets, base vertices), plus each entry's batch. */
    static final class Draws {
        private static final Draws INSTANCE = new Draws();
        private int cap;

        Draws() {
        }

        int batchOf(int i) {
            return batchOf[i];
        }
        private long counts;
        private long offsets;
        private long bases;
        private int[] batchOf = new int[0];
        /** Offset table index (region base + slot) of each entry's section; set by emit through {@link #curTex}. */
        private int[] tex = new int[0];
        private int[] tex2 = new int[0];
        int curTex;
        // scratch for grouping
        private long counts2;
        private long offsets2;
        private long bases2;
        int size;

        static Draws get() {
            return INSTANCE;
        }

        void reset() {
            size = 0;
        }

        private void grow() {
            int c = Math.max(4096, cap * 2);
            counts = MemoryUtil.nmemRealloc(counts, c * 4L);
            offsets = MemoryUtil.nmemRealloc(offsets, c * 8L);
            bases = MemoryUtil.nmemRealloc(bases, c * 4L);
            batchOf = java.util.Arrays.copyOf(batchOf, c);
            tex = java.util.Arrays.copyOf(tex, c);
            cap = c;
        }

        void add(int count, long offset, int base) {
            if (size == cap) {
                grow();
            }
            MemoryUtil.memPutInt(counts + 4L * size, count);
            MemoryUtil.memPutLong(offsets + 8L * size, offset);
            MemoryUtil.memPutInt(bases + 4L * size, base);
            tex[size] = curTex;
            size++;
        }

        int tex(int i) {
            return tex[i];
        }

        void batch(int i, int b) {
            batchOf[i] = b;
        }

        int count(int i) {
            return MemoryUtil.memGetInt(counts + 4L * i);
        }

        void setCount(int i, int count) {
            MemoryUtil.memPutInt(counts + 4L * i, count);
        }

        long offset(int i) {
            return MemoryUtil.memGetLong(offsets + 8L * i);
        }

        int base(int i) {
            return MemoryUtil.memGetInt(bases + 4L * i);
        }

        long countAddr(int i) {
            return counts + 4L * i;
        }

        long offsetAddr(int i) {
            return offsets + 8L * i;
        }

        long baseAddr(int i) {
            return bases + 4L * i;
        }

        /** Stable counting sort of the entries by batch; afterwards batch i is the contiguous run starting at b.start[i]. */
        void groupBy(Batches b) {
            // Batches are created at their first entry, in encounter order. A later return to an earlier
            // batch makes the next batch's original start smaller than its final prefix sum.
            boolean grouped = true;
            int pos = 0;
            for (int i = 0; i < b.size; i++) {
                grouped &= b.start[i] == pos;
                b.start[i] = pos;
                pos += b.n[i];
            }
            if (grouped) return;

            // Only a real shuffle needs the second set. After swapping, both sets have the same capacity.
            if (tex2.length < cap) {
                counts2 = MemoryUtil.nmemRealloc(counts2, cap * 4L);
                offsets2 = MemoryUtil.nmemRealloc(offsets2, cap * 8L);
                bases2 = MemoryUtil.nmemRealloc(bases2, cap * 4L);
                tex2 = new int[cap];
            }
            int[] fill = FILL.length >= b.size ? FILL : (FILL = new int[b.size * 2]);
            System.arraycopy(b.start, 0, fill, 0, b.size);
            for (int i = 0; i < size; i++) {
                int to = fill[batchOf[i]]++;
                MemoryUtil.memPutInt(counts2 + 4L * to, MemoryUtil.memGetInt(counts + 4L * i));
                MemoryUtil.memPutLong(offsets2 + 8L * to, MemoryUtil.memGetLong(offsets + 8L * i));
                MemoryUtil.memPutInt(bases2 + 4L * to, MemoryUtil.memGetInt(bases + 4L * i));
                tex2[to] = tex[i];
            }
            int[] tt = tex;
            tex = tex2;
            tex2 = tt;
            long t = counts;
            counts = counts2;
            counts2 = t;
            t = offsets;
            offsets = offsets2;
            offsets2 = t;
            t = bases;
            bases = bases2;
            bases2 = t;
        }

        private static int[] FILL = new int[256];
    }

    /** Numbers for /antimatter terrain and the bench. */
    static final class Stats {
        long frames;
        long cpuNs;
        long draws;
        long sections;
        long missing;
        long culled;
        long frameCpuNs;
        long frameDraws;
        long frameSections;
        long frameMissing;
        long frameCulled;
        long frameFacingSkipped;
        /** Layer draw lists reused from an earlier frame (nothing they read changed). */
        long listsReused;
        long listsVerified;
        long listsDiffered;
        /** Java-side preparation of the terrain draws (offsets, lists, batches), no GL draw work: what scales with sections. */
        long frameBuildNs;
        long buildNs;
        /** Occlusion build split (ns, summed): readback collect, gather pass, per-layer lists, uploads. */
        final long[] occNs = new long[4];
        /**
         * The same split and the Java preparation over 10 s windows of wall time (the session totals include the world
         * load): the last complete window is reported.
         */
        final long[] winOcc = new long[5];
        long winFrames;
        long winStart = System.nanoTime();
        final long[] lastWinOcc = new long[5];
        long lastWinFrames;
        long facingSkipped;
        long fogSamples;
        long foggedSections;
        long fogListSections;
        double lastCpuMs;
        long lastDraws;
        long lastSections;
        long lastCulled;
        // resident
        long capacityBytes;
        long quadsResident;
        long uploads;
        long mergedMeshes, mergedQuads, sourceQuads;
        long uploadBytes;
        long resorts;
        long resortsSkipped;
        /** Resorts vanilla asked for whose result is provably the order on the GPU (no task, no upload). */
        long resortsGated;
        /** Render thread: resortTransparency calls and their time, sorted index uploads (or same-order checks) and theirs. */
        long resortCalls;
        long resortNanos;
        long sortedUploadNanos;
        /** Draw calls per layer since the last reset (multi-draws, or single draws on the section path). */
        long[] layerDraws = new long[LAYERS];

        void resize(int n) {
            layerDraws = new long[n];
        }
        long grows;
        long growBytes;
        long staleFreed;
        long compactions;
        long compactBytes;
        long compactAborts;
        long gateVerdicts;
        long compactedBytes;
        long preparedOnRender;
        /** Section layers uploaded without pack stream data while the stream exists (marked for a rebuild). */
        long sideMissing;
        long oledStale;

        void endFrame() {
            if (frameCpuNs == 0 && frameDraws == 0) {
                return;
            }
            long now = System.nanoTime();
            if (now - winStart > 10_000_000_000L) {
                System.arraycopy(winOcc, 0, lastWinOcc, 0, winOcc.length);
                lastWinFrames = winFrames;
                java.util.Arrays.fill(winOcc, 0);
                winFrames = 0;
                winStart = now;
            }
            winFrames++;
            winOcc[4] += frameBuildNs;
            frames++;
            cpuNs += frameCpuNs;
            draws += frameDraws;
            sections += frameSections;
            missing += frameMissing;
            culled += frameCulled;
            facingSkipped += frameFacingSkipped;
            buildNs += frameBuildNs;
            frameBuildNs = 0;
            lastCpuMs = frameCpuNs / 1e6;
            lastDraws = frameDraws;
            lastSections = frameSections;
            lastCulled = frameCulled;
            frameCpuNs = 0;
            frameDraws = 0;
            frameSections = 0;
            frameMissing = 0;
            frameCulled = 0;
            frameFacingSkipped = 0;
        }

        void reset() {
            frames = 0;
            cpuNs = 0;
            draws = 0;
            sections = 0;
            missing = 0;
            culled = 0;
            facingSkipped = 0;
            mergedMeshes = mergedQuads = sourceQuads = 0;
            fogSamples = 0;
            foggedSections = 0;
            fogListSections = 0;
            buildNs = 0;
            java.util.Arrays.fill(occNs, 0);
            java.util.Arrays.fill(layerDraws, 0);
        }
    }

    public static void resetStats() {
        STATS.reset();
        // translucency sort counters restart too
        STATS.resortsGated = 0;
        STATS.resortCalls = 0;
        STATS.resortNanos = 0;
        STATS.sortedUploadNanos = 0;
        ExactSort.resetStats();
        if (Feature.DIRTY_MESH.on()) DirtyMesh.resetStats();
        Oled.resetStats();
    }

    private static double perFrame(long v) {
        return STATS.frames == 0 ? 0 : (double) v / STATS.frames;
    }

    public static double avgCpuMs() {
        return STATS.frames == 0 ? 0 : STATS.cpuNs / 1e6 / STATS.frames;
    }

    public static double avgDraws() {
        return STATS.frames == 0 ? 0 : (double) STATS.draws / STATS.frames;
    }

    public static double avgSections() {
        return STATS.frames == 0 ? 0 : (double) STATS.sections / STATS.frames;
    }

    public static double avgCulled() {
        return STATS.frames == 0 ? 0 : (double) STATS.culled / STATS.frames;
    }

    /** For F3: how many of the sections in range are drawn. */
    public static String f3() {
        return ee.vance.antimatter.client.F3Facts.part(STATS.lastSections, STATS.lastSections + STATS.lastCulled, "drawn");
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        Stats s = STATS;
        out.add("Terrain: " + stateName() + " (feature " + (Feature.TERRAIN.on() ? "on" : "off") + ", path " + "multi"
                + ", shaders " + TerrainShaders.describe() + ", " + stride + " B/vertex, face skip " + (Feature.TERRAIN_FACE_SKIP.on() ? "on" : "off")
                + ", occlusion " + (Feature.TERRAIN_OCCLUSION.on() ? "on" : "off") + ")");
        out.add(GpuSafety.line() + "; " + Occlusion.commandLine()
                + (mergeFaces ? ", merged " + STATS.mergedQuads + "/" + STATS.sourceQuads
                        + " solid quads away in " + STATS.mergedMeshes + " meshes" : ""));
        if (Feature.TERRAIN_TILES.on()) out.add(mergeFaces
                ? "Face merging removed " + STATS.mergedQuads + " quads across " + STATS.mergedMeshes + " uploads"
                : "Face merging inactive. Requires the original solid shader and no shader pack selected.");
        if (Feature.DIRTY_MESH.on()) out.add(DirtyMesh.stats());
        if (ShadowDraw.calls > 0) {
            out.add("Terrain " + ShadowDraw.line());
        }
        out.add(String.format(Locale.ROOT, "Java-side draw preparation (offsets, lists, batches): %.3f ms per frame; layer draw lists reused %d times (nothing they read changed), %d checked against a fresh build, %d differed; region offset table kept %d times",
                STATS.frames == 0 ? 0.0 : STATS.buildNs / 1e6 / STATS.frames, STATS.listsReused, STATS.listsVerified, STATS.listsDiffered, offsetsKept));
        if (STATS.frames > 0) {
            out.add(String.format(Locale.ROOT, "Occlusion build per frame: readback %.3f ms, gather %.3f ms, face skip and layer lists %.3f ms, offsets, boxes, tests and uploads %.3f ms",
                    STATS.occNs[0] / 1e6 / STATS.frames, STATS.occNs[1] / 1e6 / STATS.frames, STATS.occNs[2] / 1e6 / STATS.frames, STATS.occNs[3] / 1e6 / STATS.frames));
            long wf = Math.max(1, STATS.lastWinFrames);
            long[] w = STATS.lastWinOcc;
            out.add(String.format(Locale.ROOT, "Last 10 s window (%d frames): Java preparation %.4f ms per frame; occlusion build readback %.4f, gather %.4f, face skip and layer lists %.4f, offsets, boxes, tests and uploads %.4f ms",
                    STATS.lastWinFrames, w[4] / 1e6 / wf, w[0] / 1e6 / wf, w[1] / 1e6 / wf, w[2] / 1e6 / wf, w[3] / 1e6 / wf));
            out.add(String.format(Locale.ROOT, "Occlusion builds: %d frames, %d full walks (%d of them reusing the last walk's reads, %d sections kept, %d finding exactly the last walk), %d appends, %d list builds (%d draw entries kept, %d read, %d checked, %d differed), %d mask patches, %d test passes (%d turns skipped while settled), %d box passes, %d face passes (%d full scans, %d section decisions kept, %d evaluated of which %d had settled ones); face skip %s: %.0f quads per frame left out, %d lists built (%d quads)",
                    Occlusion.frames, Occlusion.gathers, Occlusion.regathered, Occlusion.regatherKept, Occlusion.gathersSame, Occlusion.appends, Occlusion.listBuilds, Occlusion.entriesKept, Occlusion.entriesRead, Occlusion.entriesVerified, Occlusion.entriesWrong, Occlusion.patched, Occlusion.cameraPasses, Occlusion.settledTurns, Occlusion.boxPasses, Occlusion.facePasses, Occlusion.faceScans, Occlusion.faceKept, Occlusion.faceEvalNew, Occlusion.faceEvalSettled,
                    Feature.TERRAIN_FACE_SKIP.on() ? "on" : "off", STATS.facingSkipped / (double) STATS.frames, Occlusion.skipLists, Occlusion.skipListQuads));
            out.add(FarTerrain.statsLine());
            out.add("Fog cull (on by default, changes pixels): " + (Feature.TERRAIN_FOG_CULL.on() ? "on, " + Occlusion.fogCulled + " sections left out in the last camera pass" : "off"));
        }
        out.add(String.format(Locale.ROOT, "Per frame: %.2f ms CPU in the terrain passes, %.0f draw calls, %.0f section layers drawn, %.0f sections culled (avg over %d frames; last %.2f ms, %d draws)",
                avgCpuMs(), avgDraws(), avgSections(), avgCulled(), s.frames, s.lastCpuMs, s.lastDraws));
        StringBuilder byLayer = new StringBuilder();
        for (int l = 0; layerTypes != null && l < s.layerDraws.length && l < layerTypes.length; l++) {
            byLayer.append(l == 0 ? "" : ", ").append(shortName(layerTypes[l])).append(owned[l] ? String.format(Locale.ROOT, " %.1f", perFrame(s.layerDraws[l])) : " (vanilla)");
        }
        out.add(String.format(Locale.ROOT, "Draw calls per frame by layer: %s", byLayer));
        out.add(String.format(Locale.ROOT, "Fog: %.1f of %.1f visible sections per frame entirely beyond the fog end (sampled every 32nd frame; not culled, they cover the sky)",
                s.fogSamples == 0 ? 0.0 : (double) s.foggedSections / s.fogSamples, s.fogSamples == 0 ? 0.0 : (double) s.fogListSections / s.fogSamples));
        out.add(String.format(Locale.ROOT, "GPU: opaque %.2f ms, translucent %.2f ms (timer queries); occlusion %s", gpuOpaqueMs(), gpuBlendedMs(),
                Feature.TERRAIN_OCCLUSION.on() ? OcclusionGate.describe() : "off"));
        out.add(DistantSurface.report());
        out.add("Sections prepared while still: " + TurnReady.prepared + " with blocks " + TurnReady.solid);
        out.add("Section offset tables kept while moving: " + Occlusion.tablesKept);
        out.add(String.format(Locale.ROOT, "Store: %d regions, %d pages (%d made, %d deleted), %.1f MB used of %.1f MB, %d quads (%.0f B/quad), %d uploads (%.1f MB), %d resorts (%d skipped, same order), %d grows (%.1f MB copied), %d paced (%d finished early), %d stale ranges freed, %d compactions (%.1f MB given back, %.1f MB copied, %d dropped by a change), %d meshes prepared on the render thread, %d missing%s",
                regionCount(), Pages.pageCount(), Pages.pagesMade, Pages.pagesDeleted, usedBytes() / 1048576.0, s.capacityBytes / 1048576.0, s.quadsResident,
                s.quadsResident == 0 ? 0.0 : (double) usedBytes() / s.quadsResident, s.uploads, s.uploadBytes / 1048576.0, s.resorts, s.resortsSkipped,
                s.grows, s.growBytes / 1048576.0, Arena.pacedGrows, Arena.rushedGrows, s.staleFreed, s.compactions, s.compactedBytes / 1048576.0, s.compactBytes / 1048576.0,
                s.compactAborts, s.preparedOnRender, s.missing,
                packStream ? String.format(Locale.ROOT, "; shader pack stream (%s) beside the base (%s), %d sections built again for it",
                        sideDesc(sideLayouts), packStreamBound() ? "bound: the pack draws" : "not bound: shaders off", s.sideMissing) : ""));
        if (Pages.FLIGHT_SLABS) {
            out.add(String.format(Locale.ROOT, "Flight slabs: %d opaque pages made, %d retired empty, %.2f MiB largest vertex slab, %d direct face lists",
                    Pages.slabsMade, Pages.slabsRetired, Pages.largestSlabBytes / 1048576.0, Pages.slabWrites));
        }
        if (CompactIndices.ENABLED) {
            out.add(String.format(Locale.ROOT, "Compact indices: %d opaque pages, %d switched back to 32 bits, %.2f MiB saved on face list uploads",
                    CompactIndices.pages, CompactIndices.widened, CompactIndices.savedBytes / 1048576.0));
        }
        out.add(String.format(Locale.ROOT, "Translucency per frame: render thread %.3f ms (resort requests %.3f, sorted index uploads %.3f), workers %.3f ms sorting, %d frames",
                s.frames == 0 ? 0.0 : (s.resortNanos + s.sortedUploadNanos) / 1e6 / s.frames, s.frames == 0 ? 0.0 : s.resortNanos / 1e6 / s.frames,
                s.frames == 0 ? 0.0 : s.sortedUploadNanos / 1e6 / s.frames, s.frames == 0 ? 0.0 : ExactSort.NANOS.get() / 1e6 / s.frames, s.frames));
        out.add(String.format(Locale.ROOT, "Translucency: %d resort requests, %d not needed (proven same order, no task), render thread %.2f ms in requests and %.2f ms in sorted index uploads; %d sorts on workers (%d kept the previous order after an O(n) check, %d repaired it by insertion, %d quads), %.1f ms sorting; %d sort checks against vanilla, %d differ",
                s.resortCalls, s.resortsGated, s.resortNanos / 1e6, s.sortedUploadNanos / 1e6, ExactSort.SORTS.get(), ExactSort.REUSED.get(), ExactSort.REPAIRED.get(), ExactSort.QUADS.get(),
                ExactSort.NANOS.get() / 1e6, ExactSort.CHECKED.get(), ExactSort.MISMATCH.get()));
        out.add(Staging.line() + ", " + bindsSkipped + " redundant binds skipped");
        out.add(CompactVertex.line());
        out.add(CompactVertex.packLine());
        out.addAll(Oled.lines());
        return out;
    }
}
