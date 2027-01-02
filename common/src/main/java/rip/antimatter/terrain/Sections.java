package rip.antimatter.terrain;

import com.google.common.util.concurrent.ListenableFutureTask;
import rip.antimatter.core.*;
import rip.antimatter.gl.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.chunk.*;
import net.minecraft.client.renderer.culling.*;
import net.minecraft.entity.Entity;
import net.minecraft.util.*;
import net.minecraft.world.World;
import org.lwjgl.util.vector.Vector3f;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** The game's sections and Antimatter's land: which are visible, how they get into the {@link Store}, how they are drawn. */
public final class Sections {
    /** On every RenderChunk: its entry in the list of visible sections, always the same object. */
    public interface OnSection { RenderGlobal.ContainerLocalRenderInformation am$info(); }

    /** On every CompiledChunk: what the store has of it and what can be seen through it. */
    public interface OnCompiled {
        Store.Mesh am$mesh();
        long am$open();
    }

    private static final EnumWorldBlockLayer[] LAYERS = EnumWorldBlockLayer.values();
    private static final int BLENDED = EnumWorldBlockLayer.TRANSLUCENT.ordinal();
    private static final Walk WALK = new Walk();
    /** Grows whenever any section asks to be built again. */
    public static volatile int marks;
    private static int marksSeen = -1;
    private static RenderGlobal owner;

    private Sections() {
    }

    public static boolean on() { return Feature.TERRAIN.on() && OpenGlHelper.useVbo(); }

    private static volatile boolean reload;

    private static void failed(String where, Throwable t) {
        Guard.fail(Feature.TERRAIN, where, t);
        reload = true;
    }

    public static void requestRebuild() { reload = true; }

    /** Rebuild at the next terrain boundary, before choosing the buffer path. */
    public static void begin(RenderGlobal g) {
        if (reload) {
            reload = false;
            g.loadRenderers();
        }
        rip.antimatter.mesher.Detail.update(Minecraft.getMinecraft());
        Store.clean(); // free the old buffers even after the player switches VBOs off
        if (!on()) return;
        Store.sent();
        sent = 0;
    }

    // ---- building and uploading

    private static final ThreadLocal<int[]> SPACE = new ThreadLocal<int[]>() {
        @Override protected int[] initialValue() { return new int[1 << 15]; }
    };

    /** Record animation references and groups of faces without changing the game's depth ties. */
    private static Faces.Sides inspect(WorldRenderer b, Store.Mesh m, boolean sides,int index) {
        int n = b.getVertexCount() * 7;
        int[] data = SPACE.get();
        if (data.length < n) SPACE.set(data = new int[n * 3 / 2]);
        Mem.copy(Mem.address(b.getByteBuffer()), data, 0, n);
        m.pictures = Atlas.both(m.pictures, Atlas.pictures(data, n / 28, 7, 4));
        if (index==0 && n>0 && Feature.TERRAIN_TILES.on() && rip.antimatter.shading.Shaders.enabled()==null) {
            int size=Tiles.merge(data,n);
            if (size<n) {
                m.merged=size/7;
                n=size;
                Mem.copy(data,0,Mem.address(b.getByteBuffer()),n);
            }
        }
        if (!sides) return null;
        Faces.Sides ranges=Faces.ordered(data,n,7);
        return Feature.FACE_BANDS.on() ? Faces.bands(data,n,7,ranges) : ranges;
    }

    /** A worker (or the game thread) is done with the vertices of a section. pooled: the buffers go back to the pool afterwards. */
    public static void finish(final ChunkRenderDispatcher d, final ChunkCompileTaskGenerator g, final boolean pooled) {
        final CompiledChunk c = g.getCompiledChunk();
        final RegionRenderCacheBuilder r = g.getRegionRenderCacheBuilder();
        final boolean all = g.getType() == ChunkCompileTaskGenerator.Type.REBUILD_CHUNK;
        Store.Mesh m = ((OnCompiled) c).am$mesh();
        boolean any = !all;
        if (all) for (int i = 0; i < 4; i++) if (c.isLayerStarted(LAYERS[i])) {
            any = true;
            m.sides[i] = inspect(r.getWorldRendererByLayer(LAYERS[i]), m, i != BLENDED && Feature.FACES.on(),i);
        }
        // During reload the client drains uploads once, then waits for all builders.
        // A cancelled worker can finish sorting after the drain. Return its builder exactly once.
        final AtomicBoolean claimed = new AtomicBoolean();
        Runnable up = new Runnable() {
            @Override public void run() {
                if (!claimed.compareAndSet(false, true)) return;
                try {
                    g.getLock().lock();
                    try {
                        if (g.getStatus() != ChunkCompileTaskGenerator.Status.UPLOADING) return; // somebody asked for a newer one
                        g.setStatus(ChunkCompileTaskGenerator.Status.DONE);
                    } finally {
                        g.getLock().unlock();
                    }
                    upload(g.getRenderChunk(), c, r, all);
                    if (all) g.getRenderChunk().setCompiledChunk(c);
                } catch (RuntimeException t) {
                    failed("uploading land", t);
                } finally {
                    if (pooled) d.freeRenderBuilder(r);
                }
            }
        };
        if (!any || Minecraft.getMinecraft().isCallingFromMinecraftThread()) {
            up.run();
        } else {
            g.addFinishRunnable(new Runnable() {
                @Override public void run() {
                    if (claimed.compareAndSet(false, true) && pooled) d.freeRenderBuilder(r);
                }
            });
            synchronized (d.queueChunkUploads) {
                if (!claimed.get()) d.queueChunkUploads.add(ListenableFutureTask.<Object>create(up, null));
            }
        }
    }

    private static void upload(RenderChunk s, CompiledChunk c, RegionRenderCacheBuilder r, boolean all) {
        Store.Mesh m = ((OnCompiled) c).am$mesh();
        if (!all && s.compiledChunk != c) return; // sorted for something that is gone
        BlockPos p = s.getPosition();
        for (int i = all ? 0 : BLENDED; i <= BLENDED; i++) {
            if (!c.isLayerStarted(LAYERS[i])) continue;
            WorldRenderer b = r.getWorldRendererByLayer(LAYERS[i]);
            if (i == BLENDED && m.unchanged(b.getByteBuffer(),b.getVertexCount()*Store.VERTEX) && m.layer[i]!=null) {
                m.sides[i]=null;
                b.setTranslation(0,0,0);
                continue;
            }
            Store.free(m.layer[i]);
            m.layer[i] = Store.upload(p.getX(), p.getY(), p.getZ(), b.getByteBuffer(), i==0 && m.merged>0 ? m.merged : b.getVertexCount(), m.sides[i]);
            if (m.layer[i] != null && !c.isLayerEmpty(LAYERS[i])) m.layers |= 1 << i;
            else m.layers &= ~(1 << i);
            m.sides[i] = null;
            b.setTranslation(0, 0, 0);
        }
        changed = true;
    }

    /** From any thread: a section let go of this. */
    public static void release(CompiledChunk c) {
        if (c == null || c == CompiledChunk.DUMMY) return;
        Store.drop(((OnCompiled) c).am$mesh());
        changed = true;
    }

    // ---- finding the visible ones

    private static final Walk.Sections OPEN = new Walk.Sections() {
        @Override public long open(int i) { return ((OnCompiled) owner.viewFrustum.renderChunks[i].compiledChunk).am$open(); }
    };

    // what the camera sees from inside its own section, kept while it stays in the same block
    private static BlockPos homeAt;
    private static CompiledChunk homeOf;
    private static ViewFrustum firstGrid;
    private static int lastSectionX, lastSectionY, lastSectionZ;
    private static int visibilityVersion;
    private static EnumSet<EnumFacing> homeWays = EnumSet.noneOf(EnumFacing.class);

    private static EnumSet<EnumFacing> ways(RenderGlobal g, BlockPos eye, RenderChunk home) {
        if (!eye.equals(homeAt) || homeOf != home.compiledChunk || home.isNeedsUpdate()) {
            homeAt = eye;
            homeOf = home.compiledChunk;
            homeWays = EnumSet.noneOf(EnumFacing.class);
            homeWays.addAll(g.getVisibleFacings(eye));
        }
        return homeWays.clone();
    }

    /** RenderGlobal.setupTerrain. False: the game does it itself (its debug view of the frustum). */
    public static boolean setup(RenderGlobal g, Entity e, double partial, ICamera camera, int frame, boolean spectator) {
        double eyeY = e.lastTickPosY + (e.posY - e.lastTickPosY) * partial + e.getEyeHeight();
        // The original search supplies special starting sections for cameras beyond the world.
        if (eyeY < 0 || eyeY >= 256 || !(camera instanceof Frustum) || g.debugFixedClippingHelper != null
                || g.debugFixTerrainFrustum || !Feature.WALK.on()) {
            changed = mobsOld = tilesOld = true;
            return false;
        }
        Minecraft mc = g.mc;
        if (mc.gameSettings.renderDistanceChunks != g.renderDistanceChunks) g.loadRenderers();
        try {
            owner = g;
            mc.mcProfiler.startSection("camera");
            double dx = e.posX - g.frustumUpdatePosX, dy = e.posY - g.frustumUpdatePosY, dz = e.posZ - g.frustumUpdatePosZ;
            if (g.frustumUpdatePosChunkX != e.chunkCoordX || g.frustumUpdatePosChunkY != e.chunkCoordY || g.frustumUpdatePosChunkZ != e.chunkCoordZ || dx * dx + dy * dy + dz * dz > 16) {
                g.frustumUpdatePosX = e.posX;
                g.frustumUpdatePosY = e.posY;
                g.frustumUpdatePosZ = e.posZ;
                g.frustumUpdatePosChunkX = e.chunkCoordX;
                g.frustumUpdatePosChunkY = e.chunkCoordY;
                g.frustumUpdatePosChunkZ = e.chunkCoordZ;
                g.viewFrustum.updateChunkPositions(e.posX, e.posZ);
            }
            mc.mcProfiler.endStartSection("renderlistcamera");
            double x = e.lastTickPosX + (e.posX - e.lastTickPosX) * partial, y = e.lastTickPosY + (e.posY - e.lastTickPosY) * partial, z = e.lastTickPosZ + (e.posZ - e.lastTickPosZ) * partial;
            g.renderContainer.initialize(x, y, z);
            mc.mcProfiler.endStartSection("cull");
            BlockPos eye = new BlockPos(x, y + e.getEyeHeight(), z);
            RenderChunk home = g.viewFrustum.getRenderChunk(eye);
            int sx = eye.getX() >> 4, sy = eye.getY() >> 4, sz = eye.getZ() >> 4;
            boolean first = firstGrid != g.viewFrustum || Math.abs(lastSectionX - sx) > 1
                    || Math.abs(lastSectionY - sy) > 1 || Math.abs(lastSectionZ - sz) > 1;
            if (first) {
                firstGrid = g.viewFrustum;
                homeAt = null;
                g.displayListEntitiesDirty = true;
            }
            lastSectionX = sx; lastSectionY = sy; lastSectionZ = sz;
            if (first && Feature.JOIN_FIRST_VIEW.on() && home != null && home.isNeedsUpdate()
                    && g.theWorld.isBlockLoaded(eye) && g.renderDispatcher.updateChunkNow(home)) {
                home.setNeedsUpdate(false);
            }
            if (Feature.WHOLE_VIEW.on() && visibilityVersion != Store.version) {
                visibilityVersion = Store.version;
                g.displayListEntitiesDirty = true;
            }
            g.displayListEntitiesDirty |= !g.chunksToUpdate.isEmpty() || e.posX != g.lastViewEntityX || e.posY != g.lastViewEntityY || e.posZ != g.lastViewEntityZ || e.rotationPitch != g.lastViewEntityPitch || e.rotationYaw != g.lastViewEntityYaw;
            g.lastViewEntityX = e.posX;
            g.lastViewEntityY = e.posY;
            g.lastViewEntityZ = e.posZ;
            g.lastViewEntityPitch = e.rotationPitch;
            g.lastViewEntityYaw = e.rotationYaw;
            mc.mcProfiler.endStartSection("update");
            boolean searched = g.displayListEntitiesDirty;
            if (searched) {
                g.displayListEntitiesDirty = false;
                boolean through = mc.renderChunksMany, shut = false;
                if (home != null) {
                    EnumSet<EnumFacing> ways = ways(g, eye, home);
                    if (ways.size() == 1) {
                        Vector3f v = g.getViewVector(e, partial);
                        ways.remove(EnumFacing.getFacingFromVector(v.x, v.y, v.z).getOpposite());
                    }
                    shut = ways.isEmpty() && !spectator;
                    if (!shut && spectator && g.theWorld.getBlockState(eye).getBlock().isOpaqueCube()) through = false;
                }
                ViewFrustum f = g.viewFrustum;
                WALK.size(f.countChunksX, f.countChunksY, f.countChunksZ, g.renderDistanceChunks);
                WALK.fast = Feature.SECTION_PICK.on();
                WALK.view(((Frustum) camera).clippingHelper.clippingMatrix);
                int cx = eye.getX() >> 4, cy = eye.getY() >> 4, cz = eye.getZ() >> 4;
                WALK.search(OPEN, cx, cy, cz, (float) (cx * 16 - x), (float) (cy * 16 - y), (float) (cz * 16 - z), through, shut,
                        g.frustumUpdatePosX, g.frustumUpdatePosZ);
                List<RenderGlobal.ContainerLocalRenderInformation> seen = g.renderInfos;
                seen.clear();
                RenderChunk[] all = f.renderChunks;
                for (int i = 0; i < WALK.count; i++) seen.add(((OnSection) all[WALK.found[i]]).am$info());
                changed = mobsOld = tilesOld = true;
            }
            mc.mcProfiler.endStartSection("rebuildNear");
            BlockPos origin = new BlockPos(MathHelper.floor_double(x / 16) * 16, MathHelper.floor_double(y / 16) * 16, MathHelper.floor_double(z / 16) * 16);
            // The next pass in 1.8.9 drops queued work before deciding which water to sort.
            // Keeping the old queue changes which sections get sorted after a camera move.
            g.renderDispatcher.clearChunkUpdates();
            int marked = marks;
            Set<RenderChunk> old = g.chunksToUpdate;
            if (searched || marked != marksSeen || !old.isEmpty()) {
                marksSeen = marked;
                int priority = rip.antimatter.early.GameOptions.integer("prioritizeChunkUpdates", Feature.NEARBY.on() ? 0 : 2, 0, 2);
                Set<RenderChunk> now = null;
                List<RenderGlobal.ContainerLocalRenderInformation> seen = g.renderInfos;
                for (int i = 0, n = seen.size(); i < n; i++) {
                    RenderChunk s = seen.get(i).renderChunk;
                    if (searched && !s.needsUpdate && rip.antimatter.mesher.Detail.differs(s, x, z))
                        s.setNeedsUpdate(false);
                    if (!s.needsUpdate && (old.isEmpty() || !old.contains(s))) continue;
                    g.displayListEntitiesDirty = true;
                    BlockPos p = s.getPosition();
                    double a = p.getX() + 8 - eye.getX(), b = p.getY() + 8 - eye.getY(), c = p.getZ() + 8 - eye.getZ();
                    boolean immediate = priority > 0 && g.isPositionInRenderChunk(origin, s) && s.compiledChunk != CompiledChunk.DUMMY;
                    if (!immediate && (priority < 2 || a * a + b * b + c * c >= 768)) {
                        if (now == null) now = new LinkedHashSet<RenderChunk>();
                        now.add(s);
                    } else {
                        mc.mcProfiler.startSection("build near");
                        g.renderDispatcher.updateChunkNow(s);
                        s.setNeedsUpdate(false);
                        mc.mcProfiler.endSection();
                    }
                }
                if (now != null) {
                    if (Feature.BUILD_ORDER.on() && now.size()>1) {
                        List<RenderChunk> sorted = new ArrayList<>(now);
                        sorted.sort(java.util.Comparator.comparingDouble(chunk -> {
                            BlockPos pos = chunk.getPosition();
                            double ax = pos.getX()+8-x, ay = pos.getY()+8-y, az = pos.getZ()+8-z;
                            return ax*ax+ay*ay+az*az;
                        }));
                        now.clear();
                        now.addAll(sorted);
                    }
                    now.addAll(old);
                    g.chunksToUpdate = now;
                }
            }
            Ahead.update(g,e);
            mc.mcProfiler.endSection();
        } catch (RuntimeException t) {
            failed("finding visible land", t);
        }
        return true;
    }

    // ---- the visible sections with something in them, for the drawing of mobs and chests

    private static final List<RenderGlobal.ContainerLocalRenderInformation> MOBS = new ArrayList<RenderGlobal.ContainerLocalRenderInformation>(), TILES = new ArrayList<RenderGlobal.ContainerLocalRenderInformation>();
    private static int mobsTick = -1, mobsCount = -1;
    private static boolean mobsOld = true, tilesOld = true;

    /** Mobs only change their section in a tick or when one comes or goes. */
    public static List<RenderGlobal.ContainerLocalRenderInformation> withMobs(RenderGlobal g) {
        if (!Feature.SECTION_LISTS.on()) return g.renderInfos;
        int count = g.theWorld.getLoadedEntityList().size();
        if (mobsOld || mobsTick != g.cloudTickCounter || mobsCount != count) {
            mobsOld = false;
            mobsTick = g.cloudTickCounter;
            mobsCount = count;
            MOBS.clear();
            List<RenderGlobal.ContainerLocalRenderInformation> seen = g.renderInfos;
            for (int i = 0, n = seen.size(); i < n; i++) {
                BlockPos p = seen.get(i).renderChunk.getPosition();
                if (!g.theWorld.getChunkFromChunkCoords(p.getX() >> 4, p.getZ() >> 4).getEntityLists()[p.getY() >> 4].isEmpty()) MOBS.add(seen.get(i));
            }
        }
        return MOBS;
    }

    public static List<RenderGlobal.ContainerLocalRenderInformation> withTiles(RenderGlobal g) {
        if (!Feature.SECTION_LISTS.on()) return g.renderInfos;
        if (tilesOld) {
            tilesOld = false;
            TILES.clear();
            List<RenderGlobal.ContainerLocalRenderInformation> seen = g.renderInfos;
            for (int i = 0, n = seen.size(); i < n; i++) if (!seen.get(i).renderChunk.compiledChunk.getTileEntities().isEmpty()) TILES.add(seen.get(i));
        }
        return TILES;
    }

    // ---- drawing

    private static final List<Store.Piece> casters = new ArrayList<>();

    /** Shadows may reach the view from behind the camera. Include the full local set of opaque and cutout layers. */
    public static boolean cast(double x, double y, double z, int reach) {
        if (!on() || owner == null || owner.viewFrustum == null) return false;
        casters.clear();
        for (RenderChunk section : owner.viewFrustum.renderChunks) {
            CompiledChunk compiled = section.compiledChunk;
            if (compiled == null || compiled.isEmpty()) continue;
            BlockPos p = section.getPosition();
            if (Math.abs(p.getX() + 8 - x) > reach + 48 || Math.abs(p.getZ() + 8 - z) > reach + 16) continue;
            Store.Piece[] layers = ((OnCompiled) compiled).am$mesh().layer;
            for (int k = 0; k < BLENDED; k++)
                if (layers[k] != null && !compiled.isLayerEmpty(LAYERS[k])) casters.add(layers[k]);
        }
        if (casters.isEmpty()) return false;
        try { Store.cast(casters, x, y, z); }
        finally { casters.clear(); }
        return true;
    }

    private static final List<Store.Piece>[] PIECES = lists();
    private static volatile boolean changed = true;
    private static final double[] EYE = new double[3];

    @SuppressWarnings("unchecked") private static List<Store.Piece>[] lists() { return new List[]{new ArrayList<Store.Piece>(), new ArrayList<Store.Piece>(), new ArrayList<Store.Piece>(), new ArrayList<Store.Piece>()}; }

    /** The visible pieces of every layer, near ones first, the blended ones far ones first. */
    private static void collect(RenderGlobal g) {
        changed = false;
        tilesOld = true;
        for (List<Store.Piece> l : PIECES) l.clear();
        Atlas.beginLand();
        List<RenderGlobal.ContainerLocalRenderInformation> seen = g.renderInfos;
        int n = seen.size();
        for (int i = 0; i < n; i++) {
            CompiledChunk c = seen.get(i).renderChunk.compiledChunk;
            if (c.isEmpty()) continue;
            Store.Mesh m = ((OnCompiled) c).am$mesh();
            Store.Piece[] p = m.layer;
            Atlas.land(m.pictures);
            if (Feature.CHUNK_LAYER_BITS.on()) {
                for (int bits = m.layers & ((1 << BLENDED) - 1); bits != 0; bits &= bits - 1) {
                    int k = Integer.numberOfTrailingZeros(bits);
                    PIECES[k].add(p[k]);
                }
            } else for (int k = 0; k < BLENDED; k++)
                if (p[k] != null && !c.isLayerEmpty(LAYERS[k])) PIECES[k].add(p[k]);
        }
        for (int i = n - 1; i >= 0; i--) {
            CompiledChunk c = seen.get(i).renderChunk.compiledChunk;
            if (c.isLayerEmpty(EnumWorldBlockLayer.TRANSLUCENT)) continue;
            Store.Piece p = ((OnCompiled) c).am$mesh().layer[BLENDED];
            if (p != null) PIECES[BLENDED].add(p);
        }
        Atlas.endLand();
    }

    /** RenderGlobal.renderBlockLayer. */
    public static int draw(RenderGlobal g, EnumWorldBlockLayer layer, double partial, Entity e) {
        Minecraft mc = g.mc;
        RenderHelper.disableStandardItemLighting();
        try {
            if (layer == EnumWorldBlockLayer.TRANSLUCENT) {
                mc.mcProfiler.startSection("translucent_sort");
                double a = e.posX - g.prevRenderSortX, b = e.posY - g.prevRenderSortY, c = e.posZ - g.prevRenderSortZ;
                if (a * a + b * b + c * c > 1) {
                    g.prevRenderSortX = e.posX;
                    g.prevRenderSortY = e.posY;
                    g.prevRenderSortZ = e.posZ;
                    int k = 0;
                    for (RenderGlobal.ContainerLocalRenderInformation i : g.renderInfos) if (i.renderChunk.compiledChunk.isLayerStarted(layer) && k++ < 15) g.renderDispatcher.updateTransparencyLater(i.renderChunk);
                }
                mc.mcProfiler.endSection();
            }
            mc.mcProfiler.startSection("filterempty");
            if (changed || !Feature.SECTION_LISTS.on()) collect(g);
            List<Store.Piece> pieces = PIECES[layer.ordinal()];
            double x = e.lastTickPosX + (e.posX - e.lastTickPosX) * partial, y = e.lastTickPosY + (e.posY - e.lastTickPosY) * partial, z = e.lastTickPosZ + (e.posZ - e.lastTickPosZ) * partial;
            GL.eye(EYE);
            Store.begin(x + EYE[0], y + EYE[1], z + EYE[2]);
            mc.mcProfiler.endStartSection(NAMES[layer.ordinal()]);
            mc.entityRenderer.enableLightmap();
            Store.layer=layer.ordinal();
            if (!DistantSurface.before(mc,layer,PIECES,x,y,z)
                    && (layer!=EnumWorldBlockLayer.SOLID || !Feature.PACK_DEPTH.on()
                    || !rip.antimatter.shading.Shaders.active() || !PackDepth.draw(pieces,x,y,z)))
                Store.drawSections(pieces, x, y, z);
            DistantSurface.after(layer);
            GlStateManager.resetColor();
            mc.entityRenderer.disableLightmap();
            mc.mcProfiler.endSection();
            return pieces.size();
        } catch (RuntimeException t) {
            failed("drawing land", t);
            return 0;
        }
    }

    private static final String[] NAMES = {"render_SOLID", "render_CUTOUT_MIPPED", "render_CUTOUT", "render_TRANSLUCENT"};

    /** Bytes of new land one frame may take, spread out when there is much to do. */
    public static boolean enough() { return Feature.UPLOADS.on() && (sent += Store.sent()) > rip.antimatter.frame.Governor.uploads(limit); }

    private static long sent;
    private static final long limit = Config.number("chunks.uploadKB") * 1024L;

    /** What can be seen through a section, as one number. */
    public static long open(SetVisibility v) {
        long o = 0;
        for (EnumFacing a : EnumFacing.values()) for (EnumFacing b : EnumFacing.values()) if (v.isVisible(a, b)) o |= 1L << a.ordinal() + 6 * b.ordinal();
        return o;
    }
}
