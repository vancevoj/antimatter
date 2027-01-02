package rip.antimatter.mesher;

import rip.antimatter.core.*;
import rip.antimatter.gl.Sink;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.chunk.*;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.renderer.tileentity.*;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.*;
import net.minecraft.world.*;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Builds the vertices of a section. The result is the one of the game's own code to the last bit; now and then a section is built by both and
 * compared, and the first real difference switches this off.
 */
public final class Mesher {
    private static final ThreadLocal<Mesher> OWN = new ThreadLocal<Mesher>() {
        @Override protected Mesher initialValue() { return new Mesher(); }
    };
    private static final EnumFacing[] SIDES = EnumFacing.values();
    private static final EnumWorldBlockLayer[] LAYERS = EnumWorldBlockLayer.values();
    private static final int EVERY = Config.number("mesher.verify"), FIRST = Config.number("mesher.verifyFirst");
    private static final AtomicInteger BUILT = new AtomicInteger(), COMPARED = new AtomicInteger(), RETRIED = new AtomicInteger();

    private final Region region = new Region();
    private final Shade shade = new Shade();
    private final int[] out = new int[28];
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final Flood flood = new Flood();

    private Mesher() {
    }

    /** RenderChunk.rebuildChunk. */
    public static void build(RenderChunk c, float x, float y, float z, ChunkCompileTaskGenerator g) {
        try {
            OWN.get().run(c, x, y, z, g);
        } catch (Throwable t) {
            Guard.fail(Feature.MESHER, "section " + c.getPosition(), t);
            for (EnumWorldBlockLayer l : LAYERS) {
                WorldRenderer b = g.getRegionRenderCacheBuilder().getWorldRendererByLayer(l);
                b.isDrawing = false;
                b.reset();
            }
            c.rebuildChunk(x, y, z, g); // the game's own way from now on
        }
    }

    private void run(RenderChunk c, float x, float y, float z, ChunkCompileTaskGenerator g) {
        CompiledChunk made = new CompiledChunk();
        BlockPos corner = c.getPosition();
        Region.View world;
        g.getLock().lock();
        try {
            if (g.getStatus() != ChunkCompileTaskGenerator.Status.COMPILING) return;
            world = new Region.View(c.world, corner);
            g.setCompiledChunk(made);
        } finally {
            g.getLock().unlock();
        }
        Set<TileEntity> global = new HashSet<TileEntity>();
        flood.clear();
        if (!world.extendedLevelsInChunkCache()) {
            RenderChunk.renderChunksUpdated++;
            Minecraft mc = Minecraft.getMinecraft();
            Region r = region;
            boolean simplified = Detail.build(made, corner, x, z);
            r.load(world, corner.getX(), corner.getY(), corner.getZ());
            RegionRenderCacheBuilder buffers = g.getRegionRenderCacheBuilder();
            boolean[] used = new boolean[4];
            BlockRendererDispatcher d = mc.getBlockRendererDispatcher();
            Object models = d.getBlockModelShapes().getModelManager().getMissingModel();
            boolean smooth = Minecraft.isAmbientOcclusionEnabled();
            // the game goes through x first, then y, then z
            for (int bz = 0; bz < 16; bz++) for (int by = 0; by < 16; by++) for (int bx = 0, i = Region.at(Region.EDGE, by + Region.EDGE, bz + Region.EDGE); bx < 16; bx++, i++) {
                Region.Traits t = r.traits[i];
                if (simplified && skip(r, i, t, corner.getY() + by)) continue;
                if (t.opaque) flood.solid(bx, by, bz);
                if (t.tile) {
                    pos.set(corner.getX() + bx, corner.getY() + by, corner.getZ() + bz);
                    TileEntity e = r.tileEntity(pos);
                    TileEntitySpecialRenderer<TileEntity> s = e == null ? null : TileEntityRendererDispatcher.instance.getSpecialRenderer(e);
                    if (s != null) {
                        made.addTileEntity(e);
                        if (s.forceTileEntityRender()) global.add(e);
                    }
                }
                if (t.none) continue;
                WorldRenderer b = buffers.getWorldRendererByLayerId(t.layer);
                if (!made.isLayerStarted(LAYERS[t.layer])) {
                    made.setLayerStarted(LAYERS[t.layer]);
                    c.preRenderBlocks(b, corner);
                }
                if (t.type != 3 && t.type != 1 || hidden(r, i, t, d, models)) continue;
                pos.set(corner.getX() + bx, corner.getY() + by, corner.getZ() + bz);
                if (t.type == 1) used[t.layer] |= d.renderBlock(t.state, pos, r, b);
                else used[t.layer] |= block(d, r, i, t, pos, b, smooth);
            }
            int n = BUILT.incrementAndGet();
            if (!simplified && (n <= FIRST || EVERY > 0 && n % EVERY == 0)) compare(c, corner, world, buffers, made, d);
            for (EnumWorldBlockLayer l : LAYERS) {
                if (used[l.ordinal()]) made.setLayerUsed(l);
                if (made.isLayerStarted(l)) c.postRenderBlocks(l, x, y, z, buffers.getWorldRendererByLayer(l), made);
            }
            r.clear();
        }
        made.setVisibility(flood.result());
        c.lockCompileTask.lock();
        try {
            Set<TileEntity> more = new HashSet<TileEntity>(global), less = new HashSet<TileEntity>(c.setTileEntities);
            more.removeAll(c.setTileEntities);
            less.removeAll(global);
            c.setTileEntities.clear();
            c.setTileEntities.addAll(global);
            c.renderGlobal.updateTileEntities(less, more);
        } finally {
            c.lockCompileTask.unlock();
        }
    }

    /** A whole block between whole blocks shows nothing. Only for blocks that ask by the common rule. */
    private static boolean skip(Region region, int i, Region.Traits traits, int y) {
        net.minecraft.block.Block block = traits.state.getBlock();
        if (Detail.plant(block)) return true;
        if (y > 55 || !region.dark(i) || block != net.minecraft.init.Blocks.stone
                && block != net.minecraft.init.Blocks.gravel && block != net.minecraft.init.Blocks.dirt) return false;
        for (int side : Region.AROUND) if (!region.dark(i + side)) return false;
        return true;
    }

    private static boolean hidden(Region r, int i, Region.Traits t, BlockRendererDispatcher d, Object models) {
        if (!t.opaque || !t.cube || !t.fullCube) return false;
        for (int a : Region.AROUND) if (!r.traits[i + a].opaque) return false;
        return t.onlyFaces(models, d);
    }

    // ---- one block

    private boolean block(BlockRendererDispatcher d, Region r, int i, Region.Traits t, BlockPos p, WorldRenderer b, boolean smooth) {
        IBlockState s = t.state;
        try {
            IBakedModel m = d.getModelFromBlockState(s, r, p);
            m = rip.antimatter.terrain.LeafModel.select(m, s, r, p);
            s.getBlock().setBlockBoundsBasedOnState(r, p);
            if (!t.plain || t.offset != Block.EnumOffsetType.NONE || !(b instanceof Sink))
                return d.getBlockModelRenderer().renderModel(r, m, s, p, b, true);
            boolean ao = smooth && t.glow == 0 && m.isAmbientOcclusion(), any = false;
            tintOf = null;
            double x = p.getX(), y = p.getY(), z = p.getZ();
            Sink to = (Sink) b;
            float fx = (float) (x + to.am$x()), fy = (float) (y + to.am$y()), fz = (float) (z + to.am$z());
            for (int f = 0; f < 6; f++) {
                List<BakedQuad> q = m.getFaceQuads(SIDES[f]);
                if (q.isEmpty()) continue;
                if (t.cube && t.fullCube ? r.traits[i + Region.AROUND[f]].opaque :
                        !s.getBlock().shouldSideBeRendered(r, p.offset(SIDES[f]), SIDES[f])) continue;
                quads(d, r, i, s, t, p, to, q, ao, ao ? 0 : Shade.lit(r, i + Region.AROUND[f]), false, fx, fy, fz);
                any = true;
            }
            List<BakedQuad> q = m.getGeneralQuads();
            if (!q.isEmpty()) {
                quads(d, r, i, s, t, p, to, q, ao, -1, true, fx, fy, fz);
                any = true;
            }
            return any;
        } catch (Throwable e) {
            net.minecraft.crash.CrashReport report = net.minecraft.crash.CrashReport.makeCrashReport(e, "Tesselating block in world");
            net.minecraft.crash.CrashReportCategory.addBlockInfo(report.makeCategory("Block being tesselated"), p, s.getBlock(), s.getBlock().getMetaFromState(s));
            throw new ReportedException(report);
        }
    }

    // one block often asks for the same color several times
    private IBlockState tintOf;
    private int tintIndex, tint;

    private int color(BlockRendererDispatcher d, Region r, IBlockState s, BlockPos p, int index) {
        if (tintOf == s && tintIndex == index) return tint;
        int c = s.getBlock().colorMultiplier(r, p, index);
        if (EntityRenderer.anaglyphEnable) c = TextureUtil.anaglyphColor(c);
        tintOf = s;
        tintIndex = index;
        return tint = c;
    }

    private void quads(BlockRendererDispatcher d, Region r, int i, IBlockState s, Region.Traits a, BlockPos p, Sink to, List<BakedQuad> list, boolean ao, int light, boolean each, float fx, float fy, float fz) {
        int[] o = out;
        Shade h = shade;
        for (int n = 0, size = list.size(); n < size; n++) {
            BakedQuad q = list.get(n);
            int[] v = q.getVertexData();
            int side = q.getFace().ordinal();
            if (ao || each) bounds(v, side, a.fullCube, ao);
            if (ao) {
                h.face(r, i, side, outside, part);
            } else if (each) {
                light = Shade.lit(r, outside ? i + Region.AROUND[side] : i);
            }
            System.arraycopy(v, 0, o, 0, 28);
            boolean tinted = q.hasTintIndex();
            float cr = 1, cg = 1, cb = 1;
            if (tinted) {
                int c = color(d, r, s, p, q.getTintIndex());
                cr = (c >> 16 & 255) / 255f;
                cg = (c >> 8 & 255) / 255f;
                cb = (c & 255) / 255f;
            }
            for (int k = 0; k < 4; k++) {
                int w = k * 7;
                o[w] = Float.floatToRawIntBits(fx + Float.intBitsToFloat(o[w]));
                o[w + 1] = Float.floatToRawIntBits(fy + Float.intBitsToFloat(o[w + 1]));
                o[w + 2] = Float.floatToRawIntBits(fz + Float.intBitsToFloat(o[w + 2]));
                if (ao) {
                    float m = h.color[k];
                    int c = o[w + 3];
                    if (tinted) o[w + 3] = c & 0xFF000000 | (int) ((c >> 16 & 255) * (m * cb)) << 16 | (int) ((c >> 8 & 255) * (m * cg)) << 8 | (int) ((c & 255) * (m * cr));
                    else o[w + 3] = c & 0xFF000000 | (int) ((c >> 16 & 255) * m) << 16 | (int) ((c >> 8 & 255) * m) << 8 | (int) ((c & 255) * m);
                    o[w + 6] = h.light[k];
                } else {
                    if (tinted) {
                        int c = o[w + 3];
                        o[w + 3] = c & 0xFF000000 | (int) ((c >> 16 & 255) * cb) << 16 | (int) ((c >> 8 & 255) * cg) << 8 | (int) ((c & 255) * cr);
                    }
                    o[w + 6] = light;
                }
            }
            to.am$put(o, 28);
        }
    }

    private boolean outside, part;

    /** BlockModelRenderer.fillQuadBounds. */
    private void bounds(int[] v, int side, boolean full, boolean keep) {
        float x0 = 32, y0 = 32, z0 = 32, x1 = -32, y1 = -32, z1 = -32;
        for (int k = 0; k < 28; k += 7) {
            float x = Float.intBitsToFloat(v[k]), y = Float.intBitsToFloat(v[k + 1]), z = Float.intBitsToFloat(v[k + 2]);
            x0 = Math.min(x0, x);
            y0 = Math.min(y0, y);
            z0 = Math.min(z0, z);
            x1 = Math.max(x1, x);
            y1 = Math.max(y1, y);
            z1 = Math.max(z1, z);
        }
        if (keep) {
            float[] q = shade.shape;
            q[0] = y0; q[1] = y1; q[2] = z0; q[3] = z1; q[4] = x0; q[5] = x1;
            for (int k = 0; k < 6; k++) q[6 + k] = 1 - q[k];
        }
        switch (side) {
            case 0: part = x0 >= 1.0E-4F || z0 >= 1.0E-4F || x1 <= .9999F || z1 <= .9999F; outside = (y0 < 1.0E-4F || full) && y0 == y1; break;
            case 1: part = x0 >= 1.0E-4F || z0 >= 1.0E-4F || x1 <= .9999F || z1 <= .9999F; outside = (y1 > .9999F || full) && y0 == y1; break;
            case 2: part = x0 >= 1.0E-4F || y0 >= 1.0E-4F || x1 <= .9999F || y1 <= .9999F; outside = (z0 < 1.0E-4F || full) && z0 == z1; break;
            case 3: part = x0 >= 1.0E-4F || y0 >= 1.0E-4F || x1 <= .9999F || y1 <= .9999F; outside = (z1 > .9999F || full) && z0 == z1; break;
            case 4: part = y0 >= 1.0E-4F || z0 >= 1.0E-4F || y1 <= .9999F || z1 <= .9999F; outside = (x0 < 1.0E-4F || full) && x0 == x1; break;
            default: part = y0 >= 1.0E-4F || z0 >= 1.0E-4F || y1 <= .9999F || z1 <= .9999F; outside = (x1 > .9999F || full) && x0 == x1;
        }
    }

    // ---- the check

    private static final ReentrantLock CHECK = new ReentrantLock();
    private static RegionRenderCacheBuilder spare;

    /** Builds the same blocks with the game's code. The world may change while both read it, so a difference only counts when it stays. */
    private void compare(RenderChunk c, BlockPos corner, ChunkCache world, RegionRenderCacheBuilder ours, CompiledChunk made, BlockRendererDispatcher d) {
        if (EVERY == 1) CHECK.lock(); // exhaustive verification
        else if (!CHECK.tryLock()) return; // one at a time as the buffers are large
        try {
            if (spare == null) spare = new RegionRenderCacheBuilder();
            check(c, corner, world, ours, made, d, spare);
        } finally {
            CHECK.unlock();
        }
    }

    private void check(RenderChunk c, BlockPos corner, ChunkCache world, RegionRenderCacheBuilder ours, CompiledChunk made, BlockRendererDispatcher d, RegionRenderCacheBuilder real) {
        COMPARED.incrementAndGet();
        boolean[] begun = new boolean[4];
        for (BlockPos.MutableBlockPos p : BlockPos.getAllInBoxMutable(corner, corner.add(15, 15, 15))) {
            IBlockState s = world.getBlockState(p);
            if (s.getBlock().getRenderType() == -1) continue;
            int l = s.getBlock().getBlockLayer().ordinal();
            WorldRenderer b = real.getWorldRendererByLayerId(l);
            if (!begun[l]) {
                begun[l] = true;
                c.preRenderBlocks(b, corner);
            }
            d.renderBlock(s, p, world, b);
        }
        String wrong = null;
        for (int l = 0; l < 4; l++) {
            WorldRenderer b = real.getWorldRendererByLayerId(l), a = ours.getWorldRendererByLayerId(l);
            if (begun[l] != made.isLayerStarted(LAYERS[l])) wrong = "layer " + LAYERS[l] + " " + begun[l];
            else if (begun[l]) {
                int n = b.getVertexCount(), m = a.getVertexCount();
                long at = Mem.address(b.getByteBuffer()), to = Mem.address(a.getByteBuffer());
                for (int i = 0; i < Math.min(n, m) * 7 && wrong == null; i++) if (Mem.U.getInt(at + i * 4L) != Mem.U.getInt(to + i * 4L)) wrong = LAYERS[l] + " vertex " + i / 7 + " number " + i % 7 + ": " + Integer.toHexString(Mem.U.getInt(at + i * 4L)) + " is " + Integer.toHexString(Mem.U.getInt(to + i * 4L)) + " at " + where(at, i / 28 * 28);
                if (wrong == null && n != m) wrong = LAYERS[l] + " " + n + " vertices are " + m;
            }
            if (begun[l]) {
                b.finishDrawing();
                b.setTranslation(0, 0, 0);
                b.reset();
            }
        }
        if (wrong == null || edge(c.world, corner)) return;
        if (EVERY == 1) System.err.println("Checking section " + corner + " again. " + wrong);
        String key = corner + wrong;
        if (!key.equals(suspect)) { // look at it once more
            suspect = key;
            RETRIED.incrementAndGet();
            c.setNeedsUpdate(true);
            BUILT.set(Math.min(BUILT.get(), FIRST - 1));
            return;
        }
        Guard.fail(Feature.MESHER, "section " + corner + ": " + wrong, null);
        Minecraft.getMinecraft().addScheduledTask(new Runnable() {
            @Override public void run() { if (Minecraft.getMinecraft().renderGlobal != null) Minecraft.getMinecraft().renderGlobal.loadRenderers(); }
        });
    }

    /** Beside a chunk that is not there yet the game takes daylight from it, deep below the ground too, and this builder does not. It is all built again when the chunk comes. */
    private static boolean edge(net.minecraft.world.World world, BlockPos corner) {
        for (int i = 0; i < 9; i++)
            if (world.getChunkFromChunkCoords((corner.getX() >> 4) + i % 3 - 1, (corner.getZ() >> 4) + i / 3 - 1) instanceof net.minecraft.world.chunk.EmptyChunk) return true;
        return false;
    }

    private static volatile String suspect;

    private static String where(long at, int i) {
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < 4; k++) b.append(k == 0 ? "" : ", ").append(Mem.U.getFloat(at + (i + k * 7) * 4L)).append(' ').append(Mem.U.getFloat(at + (i + k * 7 + 1) * 4L)).append(' ').append(Mem.U.getFloat(at + (i + k * 7 + 2) * 4L));
        return b.toString();
    }

    public static String stats() { return "sections " + BUILT + ", compared " + COMPARED + ", looked at twice " + RETRIED; }
}
