package ee.vance.antimatter.terrain;

import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.fx.Foreign;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Set;

/**
 * Terrain from another camera, for a shader pack's shadow pass ({@link ShaderBridge#drawTerrain}): the region store's
 * own multi-draw with its own section list. Every built section inside the other camera's frustum and distance is
 * drawn: no cave graph, no occlusion test, no face skip (the light sees the sides the player does not). The list, its
 * camera offset table, the region bases and the shader variants are this class's own, so the main camera's cached
 * lists, tables and variants are never touched.
 *
 * <p>The list belongs to the volume in world space (light rotation, projection, the anchor the view matrix is
 * translated to, distance, flags): the opaque and the translucent call of one shadow pass share it, and so do the
 * frames of a map a host spreads over several frames while the camera moves (only the camera offsets are written
 * again); mesh changes patch the regions they touch. Regions nearest the light first so early depth rejects most of
 * the overdraw. Sections in
 * the volume that need a build are built (vanilla builds only what the player's camera sees), and with the OLED world
 * on they count as seen, so shadow casters never sleep.
 *
 * <p>Render thread only. Nothing here runs until a host calls it; any failure turns it off for the session (the host
 * gets -1 and draws no terrain into its map), the main terrain path is not affected.
 */
public final class ShadowDraw {
    private ShadowDraw() {
    }

    public static final int KEEP_BUILT = 1;
    public static final int NO_FRUSTUM = 2;

    private static boolean failed;
    private static boolean warnedFormat;

    // ---- the list of the current call group
    //
    // The list belongs to the shadow volume in world space, not to the camera: the view matrix a host passes is
    // rotation * translate(t) with t = camera - anchor (a host that pins a map's cell keeps the anchor and the rotation
    // for every frame of that map while the camera moves), so a section is in the volume when proj * rotation *
    // (origin - anchor) is, whatever the camera. Membership and order are computed in that anchor space and kept while
    // the rotation, the projection, the anchor, the distance and the flags stay; only the camera offsets of the table
    // are written again per camera. Mesh changes patch the regions they touch (the CHANGED ring) instead of a full
    // rebuild. With a distance limit (camera centred) the camera is part of the key.
    private static final FrustumIntersection FRUSTUM = new FrustumIntersection();
    private static final Matrix4f MVP = new Matrix4f();
    private static final Matrix4f ROT = new Matrix4f();
    private static final Matrix4f LIST_VIEW = new Matrix4f();
    private static final Matrix4f LIST_PROJ = new Matrix4f();
    /**
     * Anchor drift tolerated as noise of one volume (blocks): at least 1/1024, and two float steps of the camera
     * coordinate (a host builds its view matrix from the float camera while it passes the double one, so far from the
     * origin the recovered anchor moves by up to a float step of the coordinate from frame to frame). Every frustum test
     * of the list is widened by the same amount, so a list kept over that drift never misses a section.
     */
    private static double anchorPad(double x, double y, double z) {
        double m = Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z)));
        return Math.max(1.0 / 1024, 2.0 * Math.ulp((float) m));
    }

    private static double listPad;
    private static boolean listValid;
    private static double listAX;
    private static double listAY;
    private static double listAZ;
    private static double listCamX;
    private static double listCamZ;
    private static double listDistance;
    private static int listFlags;
    private static long listChanges;
    private static boolean listOk;
    /** Regions of the list, nearest the light first, and their sections (grouped by region, in that order). */
    private static int regionCount;
    private static SectionData[] sections = new SectionData[4096];
    private static int sectionCount;
    /** The list per region (key: region key), the source the flat arrays are assembled from. */
    private static final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Entry> ENTRIES = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
    private static final ArrayList<Entry> POOL = new ArrayList<>();
    private static final it.unimi.dsi.fastutil.longs.LongOpenHashSet DIRTY = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private static Entry[] ordered = new Entry[64];
    private static final java.util.Comparator<Entry> NEAREST = (a, b) -> {
        int c = Float.compare(a.depth, b.depth);
        return c != 0 ? c : Long.compare(a.key, b.key);
    };

    /** One region's part of the list: its sections in slot order and its depth from the light. */
    private static final class Entry {
        Region r;
        long key;
        float depth;
        int lo;
        int hi;
        int n;
        final SectionData[] secs = new SectionData[256];
    }
    private static final Terrain.Draws DRAWS = new Terrain.Draws();
    private static final Terrain.Batches BATCHES = new Terrain.Batches();

    // ---- its offset table (texture buffer or uniform block, like the main one)
    private static int offBuffer;
    private static int offTexture;
    private static boolean offAttached;
    private static ByteBuffer offStaging;
    private static boolean ubo;
    private static final ShadowParts PARTS = new ShadowParts();
    private static final ShadowOffsets OFFSETS = new ShadowOffsets();
    private static long keptOffsets;

    // ---- the volume of the last list (change queries, builds)
    private static final FrustumIntersection VOLUME = new FrustumIntersection();
    /** Anchor of the volume (frustum tests in anchor space) and the last camera (distance, nearest first). */
    private static double volAX = Double.NaN;
    private static double volAY;
    private static double volAZ;
    private static double volX = Double.NaN;
    private static double volY;
    private static double volZ;
    private static double volDistance;
    private static double volPad;
    private static boolean volFrustum;
    private static long volFrame = -1000;
    private static int volVersion;

    // ---- section mesh changes (a ring of section keys)
    private static final int RING = 1024;
    private static final long[] CHANGED = new long[RING];
    private static long changes;

    // ---- stats
    static long calls;
    static long lists;
    static long listNs;
    static long drawn;
    static long builds;

    // ------------------------------------------------------------------ changes

    /** Render thread: a section's mesh in the store changed (uploaded or freed). */
    static void changed(Region r, int slot) {
        if (r == null) {
            return;
        }
        CHANGED[(int) (changes & (RING - 1))] = SectionPos.asLong(r.originX(slot) >> 4, r.originY(slot) >> 4, r.originZ(slot) >> 4);
        changes++;
    }

    public static long version() {
        return changes;
    }

    /**
     * True when a section mesh changed since {@code since} inside the volume of the last list (or more changed than
     * the ring remembers, or there is no list yet).
     */
    public static boolean changedSince(long since) {
        return changeDistance(since) != Double.POSITIVE_INFINITY;
    }

    /**
     * Horizontal distance (blocks) from the last list's camera to the nearest section that changed since {@code since}
     * inside that list's volume: infinity when none did, 0 when it cannot tell (more changes than the ring remembers,
     * no list yet).
     */
    public static double changeDistance(long since) {
        long now = changes;
        if (since >= now) {
            return Double.POSITIVE_INFINITY;
        }
        if (now - since > RING || Double.isNaN(volAX)) {
            return 0;
        }
        double best = Double.POSITIVE_INFINITY;
        for (long i = since; i < now; i++) {
            long k = CHANGED[(int) (i & (RING - 1))];
            int wx = SectionPos.x(k) << 4;
            int wy = SectionPos.y(k) << 4;
            int wz = SectionPos.z(k) << 4;
            if (inVolume(VOLUME, volFrustum, volDistance, volX, volZ, volAX, volAY, volAZ, volPad, wx, wy, wz, 0, 0, 0, 16, 16, 16)) {
                double x = wx - volX;
                double z = wz - volZ;
                double dx = Math.max(0, Math.max(x, -x - 16));
                double dz = Math.max(0, Math.max(z, -z - 16));
                best = Math.min(best, Math.sqrt(dx * dx + dz * dz));
            }
        }
        return best;
    }

    /**
     * A box (world corner {@code w}, bounds {@code b0..b5} relative to it) in a volume: the horizontal distance from the
     * camera ({@code cx, cz}) as vanilla's camera offsets give it, the frustum in anchor space ({@code ax, ay, az}) with
     * the box widened by {@code pad} on every side.
     */
    private static boolean inVolume(FrustumIntersection f, boolean frustum, double distance, double cx, double cz,
                                    double ax, double ay, double az, double pad, double wx, double wy, double wz,
                                    float b0, float b1, float b2, float b3, float b4, float b5) {
        if (distance > 0) {
            float sx = (float) (wx - cx);
            float sz = (float) (wz - cz);
            double dx = Math.max(0, Math.max(sx + b0, -(sx + b3)));
            double dz = Math.max(0, Math.max(sz + b2, -(sz + b5)));
            if (dx * dx + dz * dz > distance * distance) {
                return false;
            }
        }
        if (!frustum) {
            return true;
        }
        float x = (float) (wx - ax);
        float y = (float) (wy - ay);
        float z = (float) (wz - az);
        float p = (float) pad;
        return f.testAab(x + b0 - p, y + b1 - p, z + b2 - p, x + b3 + p, y + b4 + p, z + b5 + p);
    }

    // ------------------------------------------------------------------ draw

    /**
     * Draws one chunk layer from another camera into the current framebuffer with the current render state. Returns
     * the sections drawn, or -1 when the store cannot (not active, layer not in the store, shader not patchable).
     */
    public static int draw(Matrix4f view, Matrix4f proj, double camX, double camY, double camZ, double distance, RenderType layer,
                           ShaderInstance shader, int flags) {
        return draw(view, proj, camX, camY, camZ, distance, layer, shader, flags, 0, 1);
    }

    /**
     * {@link #draw} limited to one part of {@code parts} of the list's sections (a host that spreads one map over
     * several frames): a section belongs to part {@code floorMod(x + 3 z + 5 y, parts)} of its section coordinates, so
     * every section is in exactly one part however the list changes between the frames, and the parts are even over a
     * grid of sections.
     */
    public static int draw(Matrix4f view, Matrix4f proj, double camX, double camY, double camZ, double distance, RenderType layer,
                           ShaderInstance shader, int flags, int part, int parts) {
        if (failed || shader == null || !Terrain.active()) {
            return -1;
        }
        int l = -1;
        for (int i = 0; i < Terrain.LAYERS; i++) {
            if (Terrain.layerType(i) == layer) {
                l = i;
                break;
            }
        }
        if (l < 0 || !Terrain.owned[l]) {
            return -1;
        }
        try {
            if (l == Terrain.solidIndex && Terrain.mergeFaces) {
                Terrain.requestFullFormat();
                return -1;
            }
            calls++;
            if (!Terrain.sideReady()) {
                return -1;
            }
            TerrainShaders.Variant v = TerrainShaders.other(l, shader);
            if (v == null || v.locBase == -3 || v.locBase == -4) {
                return -1;
            }
            // a fixed point base needs the decode in the program: one that cannot take it gets float positions
            if (Terrain.format() == Terrain.FORMAT_FIXED && !v.fixedPosition && (v.compactSafe || Terrain.packStreamBound())) {
                Log.info("Terrain: another camera's shader " + shader.getName() + " reads float positions, store goes back to float position vertices");
                Terrain.requestFloatPositions();
                return -1;
            }
            if (Terrain.format() != Terrain.FORMAT_BLOCK && !v.compactSafe && !Terrain.packStreamBound()) {
                if (!warnedFormat) {
                    warnedFormat = true;
                    Log.info("Terrain: another camera's shader " + shader.getName() + " reads full vertices, store goes back to 32 byte vertices");
                }
                Terrain.requestFullFormat();
                return -1;
            }
            if (!list(view, proj, camX, camY, camZ, distance, flags)) {
                return -1;
            }
            return drawLayer(l, v, view, proj, parts > 1 ? part : -1, Math.max(1, parts));
        } catch (Throwable t) {
            failed = true;
            Log.error("Terrain: drawing from another camera failed, off for this session", t);
            return -1;
        } finally {
            Terrain.forgetApplied();
        }
    }

    private static final Matrix4f PREV_VIEW = new Matrix4f();
    private static final Matrix4f PREV_PROJ = new Matrix4f();
    private static long sPatchRegions;

    /**
     * The section list for this call group: kept while the volume (rotation, projection, anchor, distance, flags) is
     * the same, patched where meshes changed, the camera offsets written again when the camera moved.
     */
    private static boolean list(Matrix4f view, Matrix4f proj, double camX, double camY, double camZ, double distance, int flags) {
        long frame = Terrain.frame();
        // the anchor: view = rotation * translate(t) with t = camera - anchor, so t solves rotation * t = translation
        double ax = camX;
        double ay = camY;
        double az = camZ;
        {
            double a = view.m00(), b = view.m10(), c = view.m20();
            double d = view.m01(), e = view.m11(), f = view.m21();
            double g = view.m02(), h = view.m12(), i = view.m22();
            double tx = view.m30(), ty = view.m31(), tz = view.m32();
            double det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g);
            if (Math.abs(det) > 1e-9) {
                double sx = (tx * (e * i - f * h) - b * (ty * i - f * tz) + c * (ty * h - e * tz)) / det;
                double sy = (a * (ty * i - f * tz) - tx * (d * i - f * g) + c * (d * tz - ty * g)) / det;
                double sz = (a * (e * tz - ty * h) - b * (d * tz - ty * g) + tx * (d * h - e * g)) / det;
                ax = camX - sx;
                ay = camY - sy;
                az = camZ - sz;
            }
        }
        volX = camX;
        volY = camY;
        volZ = camZ;
        boolean same = listValid && flags == listFlags && distance == listDistance && proj.equals(LIST_PROJ)
                && sameRotation(view, LIST_VIEW) && Math.abs(ax - listAX) <= listPad && Math.abs(ay - listAY) <= listPad
                && Math.abs(az - listAZ) <= listPad && (distance <= 0 || camX == listCamX && camZ == listCamZ);
        boolean changed = true;
        if (!same) {
            listValid = true;
            listFlags = flags;
            listDistance = distance;
            LIST_VIEW.set(view);
            LIST_PROJ.set(proj);
            listAX = ax;
            listAY = ay;
            listAZ = az;
            listPad = anchorPad(camX, camY, camZ);
            listCamX = camX;
            listCamZ = camZ;
            ROT.set(view).setTranslation(0, 0, 0);
            proj.mul(ROT, MVP);
            // Only the four sides of the light's box count, not its two ends: packs squeeze the depth into the map (by
            // five in most of them), so that at sunset a hill far towards the sun still casts, and lies in the shade itself.
            MVP.m02(0).m12(0).m22(0).m32(0);
            FRUSTUM.set(MVP, false);
            VOLUME.set(MVP, false);
            volAX = ax;
            volAY = ay;
            volAZ = az;
            volPad = listPad;
            volDistance = distance;
            volFrustum = (flags & NO_FRUSTUM) == 0;
            volVersion++;
            full();
        } else if (changes != listChanges) {
            if (changes - listChanges > RING) {
                full();
            } else {
                patch();
            }
        } else {
            changed = false;
        }
        if (changed) {
            PARTS.invalidate();
            if (regionCount == 0) {
                listOk = true;
            } else if (offBuffer != 0 && OFFSETS.matches(camX, camY, camZ, Feature.TERRAIN_UBO.on()) && covered()) {
                keptOffsets++;
                listOk = true;
            } else {
                listOk = offsets(camX, camY, camZ);
            }
        } else if (regionCount > 0 && !OFFSETS.matches(camX, camY, camZ, Feature.TERRAIN_UBO.on())) {
            listOk = offsets(camX, camY, camZ);
        }
        if ((flags & KEEP_BUILT) != 0 && (listOk || !same)) {
            volFrame = frame;
        }
        return listOk;
    }

    private static boolean sameRotation(Matrix4f a, Matrix4f b) {
        return a.m00() == b.m00() && a.m01() == b.m01() && a.m02() == b.m02()
                && a.m10() == b.m10() && a.m11() == b.m11() && a.m12() == b.m12()
                && a.m20() == b.m20() && a.m21() == b.m21() && a.m22() == b.m22();
    }

    /** Every section of the last table still has its offset there (same camera): the table stays. */
    private static boolean covered() {
        for (int i = 0; i < regionCount; i++) {
            Region r = sortedRegions[i];
            for (int k = sortedFirst[i]; k < sortedEnd[i]; k++) {
                if (!OFFSETS.covers(r, sections[k].slot)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Every region of the store tested again. */
    private static void full() {
        long t0 = System.nanoTime();
        for (Entry e : ENTRIES.values()) {
            give(e);
        }
        ENTRIES.clear();
        DIRTY.clear();
        listChanges = changes;
        boolean frustum = (listFlags & NO_FRUSTUM) == 0;
        for (Region r : Terrain.regions()) {
            Entry e = take();
            if (region(r, e, FRUSTUM, frustum, listDistance, listCamX, listCamZ, listAX, listAY, listAZ, listPad, LIST_VIEW)) {
                ENTRIES.put(r.key, e);
            } else {
                give(e);
            }
        }
        assemble();
        long dt = System.nanoTime() - t0;
        lists++;
        listNs += dt;
    }

    /** Only the regions whose section meshes changed since the list (the CHANGED ring) are tested again. */
    private static void patch() {
        for (long i = listChanges; i < changes; i++) {
            long k = CHANGED[(int) (i & (RING - 1))];
            DIRTY.add(Region.key(SectionPos.x(k), SectionPos.y(k), SectionPos.z(k)));
        }
        listChanges = changes;
        boolean frustum = (listFlags & NO_FRUSTUM) == 0;
        var it = DIRTY.iterator();
        while (it.hasNext()) {
            long key = it.nextLong();
            Entry old = ENTRIES.remove(key);
            if (old != null) {
                give(old);
            }
            Region r = Terrain.region(key);
            Entry e = take();
            if (r != null && region(r, e, FRUSTUM, frustum, listDistance, listCamX, listCamZ, listAX, listAY, listAZ, listPad, LIST_VIEW)) {
                ENTRIES.put(key, e);
            } else {
                give(e);
            }
        }
        sPatchRegions += DIRTY.size();
        DIRTY.clear();
        assemble();
    }

    private static Entry take() {
        return POOL.isEmpty() ? new Entry() : POOL.remove(POOL.size() - 1);
    }

    private static void give(Entry e) {
        java.util.Arrays.fill(e.secs, 0, e.n, null);
        e.n = 0;
        e.r = null;
        POOL.add(e);
    }

    /**
     * One region's sections in the volume, in slot order, and the region's depth from the light; false when none is.
     * Writes nothing but {@code e}.
     */
    private static boolean region(Region r, Entry e, FrustumIntersection f, boolean frustum, double distance, double cx, double cz,
                                  double ax, double ay, double az, double pad, Matrix4f view) {
        e.n = 0;
        if (r.sections <= 0) {
            return false;
        }
        int wx = r.rx * Region.SX << 4;
        int wy = r.ry * Region.SY << 4;
        int wz = r.rz * Region.SZ << 4;
        if (!inVolume(f, frustum, distance, cx, cz, ax, ay, az, pad, wx, wy, wz, 0, 0, 0, Region.SX * 16, Region.SY * 16, Region.SZ * 16)) {
            return false;
        }
        int n = 0;
        int lo = 256;
        int hi = -1;
        SectionData[] members = r.members;
        for (int slot = 0; slot < 256; slot++) {
            SectionData d = members[slot];
            if (d == null || d.region != r || d.empty()) {
                continue;
            }
            float[] b = d.unionBounds();
            if (!inVolume(f, frustum, distance, cx, cz, ax, ay, az, pad, r.originX(slot), r.originY(slot), r.originZ(slot),
                    b == null ? 0 : b[0], b == null ? 0 : b[1], b == null ? 0 : b[2],
                    b == null ? 16 : b[3], b == null ? 16 : b[4], b == null ? 16 : b[5])) {
                continue;
            }
            e.secs[n++] = d;
            lo = Math.min(lo, slot);
            hi = Math.max(hi, slot);
        }
        e.n = n;
        if (n == 0) {
            return false;
        }
        // depth from the light: the third row of the view matrix (view space looks down -Z), in anchor space
        float x = (float) (wx - ax) + Region.SX * 8;
        float y = (float) (wy - ay) + Region.SY * 8;
        float z = (float) (wz - az) + Region.SZ * 8;
        e.r = r;
        e.key = r.key;
        e.lo = lo;
        e.hi = hi;
        e.depth = -(view.m02() * x + view.m12() * y + view.m22() * z);
        return true;
    }

    /** The flat list from the entries: regions nearest the light first (ties by region key), their sections in slot order. */
    private static void assemble() {
        int n = ENTRIES.size();
        if (ordered.length < n) {
            ordered = new Entry[n * 2];
        }
        int i = 0;
        for (Entry e : ENTRIES.values()) {
            ordered[i++] = e;
        }
        java.util.Arrays.sort(ordered, 0, n, NEAREST);
        if (sortedRegions.length < n + 1) {
            sortedRegions = java.util.Arrays.copyOf(sortedRegions, n * 2 + 1);
            sortedFirst = new int[n * 2 + 1];
            sortedEnd = new int[n * 2 + 1];
        }
        int was = sectionCount;
        int wasRegions = regionCount;
        int sc = 0;
        for (i = 0; i < n; i++) {
            Entry e = ordered[i];
            if (sections.length < sc + e.n) {
                sections = java.util.Arrays.copyOf(sections, Math.max(sections.length * 2, sc + e.n));
            }
            sortedRegions[i] = e.r;
            sortedFirst[i] = sc;
            System.arraycopy(e.secs, 0, sections, sc, e.n);
            sc += e.n;
            sortedEnd[i] = sc;
            e.r.shadowMin = e.lo;
            e.r.shadowMax = e.hi;
        }
        if (was > sc) {
            java.util.Arrays.fill(sections, sc, was, null);
        }
        if (wasRegions > n) {
            java.util.Arrays.fill(sortedRegions, n, wasRegions, null);
        }
        java.util.Arrays.fill(ordered, 0, n, null);
        regionCount = n;
        sectionCount = sc;
    }

    /** Regions nearest the light first, each with its run of {@link #sections}. */
    private static Region[] sortedRegions = new Region[64];
    private static int[] sortedFirst = new int[65];
    private static int[] sortedEnd = new int[65];

    private static final FrustumIntersection CAMERA_SPACE = new FrustumIntersection();
    private static final Matrix4f CAMERA_MVP = new Matrix4f();

    /** Writes and uploads this list's camera offsets; region bases in this table go to {@code Region.shadowBase}. */
    private static boolean offsets(double camX, double camY, double camZ) {
        ubo = Feature.TERRAIN_UBO.on();
        // Invalidate before assigning bases, even if this table later exceeds the texture limit.
        OFFSETS.replace(camX, camY, camZ, ubo);
        int cursor = 0;
        for (int i = 0; i < regionCount; i++) {
            Region r = sortedRegions[i];
            if (ubo) {
                r.shadowBase = cursor;
                cursor += 256;
            } else {
                r.shadowBase = cursor - r.shadowMin;
                cursor += r.shadowMax - r.shadowMin + 1;
            }
        }
        if (!ubo && cursor > Terrain.Offsets.maxTexels()) {
            return false;
        }
        int need = Math.max(1, cursor) * 16 + (ubo ? 4096 : 0);
        if (offStaging == null || offStaging.capacity() < need) {
            if (offStaging != null) {
                MemoryUtil.memFree(offStaging);
            }
            offStaging = MemoryUtil.memAlloc(Math.max(need + (need >> 1), 1 << 16));
        }
        long a = MemoryUtil.memAddress(offStaging);
        for (int i = 0; i < regionCount; i++) {
            Region r = sortedRegions[i];
            OFFSETS.start(r);
            for (int k = sortedFirst[i]; k < sortedEnd[i]; k++) {
                SectionData d = sections[k];
                int slot = d.slot;
                OFFSETS.add(r, slot);
                long p = a + 16L * (r.shadowBase + slot);
                // exactly vanilla's ChunkOffset values: (float) (origin - camera) in double
                MemoryUtil.memPutFloat(p, (float) ((double) r.originX(slot) - camX));
                MemoryUtil.memPutFloat(p + 4, (float) ((double) r.originY(slot) - camY));
                MemoryUtil.memPutFloat(p + 8, (float) ((double) r.originZ(slot) - camZ));
                MemoryUtil.memPutFloat(p + 12, 0f);
            }
        }
        if (offBuffer == 0) {
            offBuffer = TerrainGl.bufCreate();
            offTexture = TerrainGl.textureCreate();
            offAttached = false;
        }
        TerrainGl.bufData(offBuffer, need, a, TerrainGl.STREAM);
        if (!offAttached) {
            TerrainGl.textureBufferBind(TerrainShaders.OFFSET_UNIT, offTexture, offBuffer);
            offAttached = true;
        }
        return true;
    }

    private static int drawLayer(int l, TerrainShaders.Variant v, Matrix4f view, Matrix4f proj, int part, int parts) {
        if (regionCount == 0) {
            return 0;
        }
        Terrain.Draws dr = DRAWS;
        Terrain.Batches b = BATCHES;
        dr.reset();
        b.reset();
        int count = 0;
        boolean indexedParts = part >= 0 && part < parts && parts <= ShadowParts.MAX;
        if (indexedParts) {
            PARTS.prepare(parts, sortedRegions, regionCount, sortedFirst, sortedEnd, sections, sectionCount);
        }
        for (int i = 0; i < regionCount; i++) {
            Region r = sortedRegions[i];
            int regionBatches = b.size;
            int first = indexedParts ? PARTS.first(i, part) : sortedFirst[i];
            for (int k = first; k >= 0 && k < sortedEnd[i]; k = indexedParts ? PARTS.next(k) : k + 1) {
                SectionData d = sections[k];
                if (!indexedParts && part >= 0 && ShadowParts.part(r, d.slot, parts) != part) {
                    continue;
                }
                if (d.vCount[l] == 0 || d.region != r || d.page[l] == null) {
                    continue;
                }
                Pages.Page pg = d.page[l];
                int kind = d.iStart[l] >= 0 ? 1 : 0;
                int batch = -1;
                for (int j = regionBatches; j < b.size; j++) {
                    if (b.page[j] == pg && b.kind[j] == kind) {
                        batch = j;
                        break;
                    }
                }
                int at = dr.size;
                if (batch < 0) {
                    batch = b.add(pg, r, kind, at);
                }
                if (kind == 1) {
                    dr.add(Math.min(d.iCount[l], d.iValid[l]), (long) d.iStart[l] * 4, d.vStart[l]);
                } else {
                    dr.add(d.iCount[l], 0L, d.vStart[l]);
                }
                dr.batch(at, batch);
                b.n[batch]++;
                count++;
            }
        }
        if (b.size == 0) {
            return 0;
        }
        dr.groupBy(b);
        use(v, view, proj);
        int quadId = Terrain.QuadIndex.id();
        int instBuf = Terrain.SecOffsets.id();
        for (int i = 0; i < b.size; i++) {
            Region r = b.region[i];
            if (v.locBase >= 0) {
                TerrainGl.uniform1i(v.locBase, r.shadowBase);
            } else {
                TerrainGl.uniformRange(TerrainShaders.OFFSET_BINDING, offBuffer, 16L * r.shadowBase, 4096);
            }
            boolean indexed = (b.kind[i] & 1) == 1;
            b.page[i].bind(indexed, Terrain.format(), quadId, instBuf);
            GpuSafety.entries(dr, b.start[i], b.n[i], b.page[i], indexed, "shadow draw");
            TerrainGl.multiDrawBaseVertex(dr.countAddr(b.start[i]), dr.offsetAddr(b.start[i]), b.n[i], dr.baseAddr(b.start[i]));
        }
        v.shader.clear();
        VertexBuffer.unbind();
        BufferUploader.invalidate();
        drawn += count;
        return count;
    }

    /** Makes the variant current: vanilla's uniforms from this camera, the host's own, this list's offset table. */
    private static void use(TerrainShaders.Variant v, Matrix4f view, Matrix4f proj) {
        if (!v.drawn) {
            v.drawn = true; // first draw: compile work on drivers that compile there, not a GPU hang
            ee.vance.antimatter.probe.CompileWindow.programsMade();
        }
        ShaderInstance sh = v.shader;
        sh.setDefaultUniforms(VertexFormat.Mode.QUADS, view, proj, Minecraft.getInstance().getWindow());
        sh.apply();
        if (v.mirror.length > 0) {
            TerrainGl.mirror(v.from.getId(), v.mirror, v.mirrorFrom);
        }
        ShaderBridge.Host host = ShaderBridge.host();
        if (host != null) {
            host.onUse(v.from, sh.getId());
        }
        if (v.locOffsets >= 0) {
            TerrainGl.uniform1i(v.locOffsets, TerrainShaders.OFFSET_UNIT);
            TerrainGl.textureBufferBind(TerrainShaders.OFFSET_UNIT, offTexture, 0);
        }
        BufferUploader.invalidate();
    }

    /** The host closed a shader it drew with. */
    public static void release(ShaderInstance shader) {
        TerrainShaders.release(shader);
    }

    /** Store restart: tables go with the store. */
    static void deleteAll() {
        if (offBuffer != 0) {
            TerrainGl.bufDelete(offBuffer);
            TerrainGl.textureDelete(offTexture);
            offBuffer = 0;
            offTexture = 0;
            offAttached = false;
        }
        listValid = false;
        PARTS.invalidate();
        listOk = false;
        for (Entry e : ENTRIES.values()) {
            give(e);
        }
        ENTRIES.clear();
        DIRTY.clear();
        java.util.Arrays.fill(sections, null);
        java.util.Arrays.fill(sortedRegions, null);
        regionCount = 0;
        sectionCount = 0;
    }

    // ------------------------------------------------------------------ shadow casters built and kept

    private static final ArrayList<RenderSection> PENDING = new ArrayList<>();
    private static long walkNs;
    private static int walkedVolume = -1;

    /**
     * Render thread, compileSections RETURN (after vanilla scheduled the builds the player's view needs): sections
     * inside the last volume drawn with {@link #KEEP_BUILT} that need a build are built, nearest first, only with idle
     * builders (nothing while any build waits in the queue, at most one per spare builder thread per frame, within
     * 1 ms), so they never delay what the player sees; with the OLED world on they count as seen. Nothing runs while no
     * host draws with it (one comparison per frame).
     */
    public static void wake(ViewArea area, SectionRenderDispatcher dispatcher, ClientLevel level) {
        if (failed || area == null || dispatcher == null || level == null || Terrain.frame() - volFrame > 240 || Double.isNaN(volAX)) {
            return;
        }
        try {
            long now = System.nanoTime();
            if (volVersion != walkedVolume || now - walkNs > 250_000_000L) {
                walkedVolume = volVersion;
                walkNs = now;
                walk(area);
            }
            if (!PENDING.isEmpty() && dispatcher.getToBatchCount() == 0) {
                schedule(level, dispatcher, now);
            }
        } catch (Throwable t) {
            failed = true;
            Log.error("Terrain: building another camera's sections failed, off for this session", t);
        }
    }

    // Check only when a shader first requests caster builds. The OLED world mixin also visits clean
    // sections to update their last-seen time. Preserve the original call order for modified accessors.
    private static final class CasterWalk {
        static final boolean DIRTY_FIRST = !Feature.TERRAIN_OLED.onAtStart()
                && Foreign.touching(RenderSection.class.getName(), Set.of("isDirty", "getOrigin")) == null;
    }

    private static void walk(ViewArea area) {
        PENDING.clear();
        RenderSection[] all = area.sections;
        boolean dirtyFirst = CasterWalk.DIRTY_FIRST;
        for (RenderSection s : all) {
            boolean checked = dirtyFirst && s.getClass() == RenderSection.class;
            if (checked && !s.isDirty()) continue;
            BlockPos o = s.getOrigin();
            if (!inVolume(VOLUME, volFrustum, volDistance, volX, volZ, volAX, volAY, volAZ, volPad, o.getX(), o.getY(), o.getZ(), 0, 0, 0, 16, 16, 16)) {
                continue;
            }
            if (!checked) Oled.keep(s);
            // a build without every neighbour chunk is cancelled and marks the section dirty again (vanilla's
            // RebuildTask): those wait until the chunks around them arrive, as vanilla's own builds do
            if ((checked || s.isDirty()) && s.hasAllNeighbors()) {
                PENDING.add(s);
            }
        }
        if (PENDING.size() > 1) {
            PENDING.sort((a, b) -> Double.compare(distSq(a), distSq(b)));
        }
    }

    private static double distSq(RenderSection s) {
        BlockPos o = s.getOrigin();
        double dx = o.getX() + 8 - volX;
        double dy = o.getY() + 8 - volY;
        double dz = o.getZ() + 8 - volZ;
        return dx * dx + dy * dy + dz * dz;
    }

    private static final int SPARE = Math.max(1, ee.vance.antimatter.machine.Machine.THREADS - 2);

    private static void schedule(ClientLevel level, SectionRenderDispatcher dispatcher, long t0) {
        long budget = 1_000_000L;
        var light = level.getLightEngine();
        RenderRegionCache cache = null;
        int done = 0;
        int i = 0;
        for (; i < PENDING.size(); i++) {
            RenderSection s = PENDING.get(i);
            if (!s.isDirty()) {
                continue;
            }
            BlockPos o = s.getOrigin();
            if (!s.hasAllNeighbors() || !light.lightOnInSection(SectionPos.of(o))) {
                continue;
            }
            if (cache == null) {
                cache = new RenderRegionCache();
            }
            s.rebuildSectionAsync(dispatcher, cache);
            s.setNotDirty();
            done++;
            if (done >= SPARE || System.nanoTime() - t0 > budget) {
                i++;
                break;
            }
        }
        builds += done;
        if (i >= PENDING.size()) {
            PENDING.clear();
        } else {
            PENDING.subList(0, i).clear();
        }
    }

    // ------------------------------------------------------------------ stats

    public static String line() {
        return String.format(java.util.Locale.ROOT, "other camera: %d calls, %d lists (%.3f ms each), %d section draws, %d builds, %d offset uploads avoided%s",
                calls, lists, lists == 0 ? 0 : listNs / 1e6 / lists, drawn, builds, keptOffsets, failed ? ", failed" : "");
    }
}
