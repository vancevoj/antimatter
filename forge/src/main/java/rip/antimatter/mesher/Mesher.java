package rip.antimatter.mesher;

import rip.antimatter.core.*;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.chunk.*;
import net.minecraft.client.renderer.tileentity.*;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.*;
import net.minecraft.util.math.*;
import net.minecraft.world.ChunkCache;
import net.minecraftforge.client.ForgeHooksClient;

import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Builds a section on Forge: Forge and the mods keep their own drawing of blocks, with its lighting and its events, but they read the world out
 * of a {@link Region}, and what is hidden on all sides is not asked at all.
 */
public final class Mesher {
    private static final ThreadLocal<Mesher> OWN = new ThreadLocal<Mesher>() {
        @Override protected Mesher initialValue() { return new Mesher(); }
    };
    private static final BlockRenderLayer[] LAYERS = BlockRenderLayer.values();
    private static final AtomicInteger BUILT = new AtomicInteger();

    private final ForgeRegion region = new ForgeRegion();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final Flood flood = new Flood();

    private Mesher() {
    }

    /** RenderChunk.rebuildChunk. */
    public static void build(RenderChunk c, float x, float y, float z, ChunkCompileTaskGenerator g) {
        try {
            OWN.get().run(c, x, y, z, g);
        } catch (Throwable t) {
            ForgeHooksClient.setRenderLayer(null);
            Guard.fail(Feature.MESHER, "section " + c.getPosition(), t);
            for (BlockRenderLayer l : LAYERS) {
                BufferBuilder b = g.getRegionRenderCacheBuilder().getWorldRendererByLayer(l);
                b.isDrawing = false;
                b.reset();
            }
            c.rebuildChunk(x, y, z, g); // Forge's own way from now on
        }
    }

    private void run(RenderChunk c, float x, float y, float z, ChunkCompileTaskGenerator g) {
        CompiledChunk made = new CompiledChunk();
        g.getLock().lock();
        try {
            if (g.getStatus() != ChunkCompileTaskGenerator.Status.COMPILING) return;
            g.setCompiledChunk(made);
        } finally {
            g.getLock().unlock();
        }
        BlockPos corner = new BlockPos(c.getPosition());
        ChunkCache world = c.worldView;
        Set<TileEntity> global = new HashSet<TileEntity>();
        flood.clear();
        if (!world.isEmpty()) {
            RenderChunk.renderChunksUpdated++;
            BlockRendererDispatcher d = Minecraft.getMinecraft().getBlockRendererDispatcher();
            Object models = d.getBlockModelShapes().getModelManager().getMissingModel();
            boolean simplified = Detail.build(made, corner, x, z);
            Region r = region;
            r.load((Region.View) world, corner.getX(), corner.getY(), corner.getZ());
            RegionRenderCacheBuilder buffers = g.getRegionRenderCacheBuilder();
            boolean[] used = new boolean[4];
            for (int bz = 0; bz < 16; bz++) for (int by = 0; by < 16; by++) for (int bx = 0, i = Region.at(Region.EDGE, by + Region.EDGE, bz + Region.EDGE); bx < 16; bx++, i++) {
                Region.Traits t = r.traits[i];
                Block block = t.state.getBlock();
                if (t.opaque) flood.solid(bx, by, bz);
                if (simplified && Detail.omit(r, i, t, corner.getY() + by)) continue;
                boolean at = false;
                if (block.hasTileEntity(t.state)) {
                    pos.setPos(corner.getX() + bx, corner.getY() + by, corner.getZ() + bz);
                    at = true;
                    TileEntity e = r.tileEntity(pos);
                    TileEntitySpecialRenderer<TileEntity> s = e == null ? null : TileEntityRendererDispatcher.instance.getRenderer(e);
                    if (s != null) if (s.isGlobalRenderer(e)) global.add(e); else made.addTileEntity(e);
                }
                boolean hidden = hidden(r, i, t, d, models);
                for (int l = 0; l < 4; l++) {
                    if (!block.canRenderInLayer(t.state, LAYERS[l])) continue;
                    if (t.none) continue;
                    BufferBuilder b = buffers.getWorldRendererByLayerId(l);
                    if (!made.isLayerStarted(LAYERS[l])) {
                        made.setLayerStarted(LAYERS[l]);
                        c.preRenderBlocks(b, c.position);
                    }
                    if (hidden) continue;
                    if (!at) {
                        pos.setPos(corner.getX() + bx, corner.getY() + by, corner.getZ() + bz);
                        at = true;
                    }
                    ForgeHooksClient.setRenderLayer(LAYERS[l]);
                    used[l] |= d.renderBlock(t.state, pos, r, b);
                }
            }
            ForgeHooksClient.setRenderLayer(null);
            BUILT.incrementAndGet();
            for (BlockRenderLayer l : LAYERS) {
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

    /** A whole block of the game between whole blocks. Blocks of mods are always asked: they may show themselves for reasons of their own. */
    private static boolean hidden(Region r, int i, Region.Traits t, BlockRendererDispatcher d, Object models) {
        if (!t.opaque || !t.fullCube || !common(t.state.getBlock())) return false;
        for (int a : Region.AROUND) if (!r.traits[i + a].opaque || !common(r.traits[i + a].state.getBlock())) return false;
        return t.onlyFaces(models, d);
    }

    private static final java.util.concurrent.ConcurrentHashMap<Class<?>, Boolean> COMMON = new java.util.concurrent.ConcurrentHashMap<Class<?>, Boolean>();

    /** Whether a block leaves both questions (is my side drawn, do I hide yours) to the common rule. */
    private static boolean common(Block b) {
        if (!b.getClass().getName().startsWith("net.minecraft.block.")) return false;
        Boolean c = COMMON.get(b.getClass());
        if (c == null) {
            boolean own = false;
            for (Class<?> k = b.getClass(); k != Block.class && !own; k = k.getSuperclass()) for (Method m : k.getDeclaredMethods()) {
                String n = m.getName();
                own |= n.equals("doesSideBlockRendering") || n.equals("shouldSideBeRendered") || n.equals("func_176225_a") || n.equals("getExtendedState") || n.equals("canRenderInLayer");
            }
            COMMON.put(b.getClass(), c = !own);
        }
        return c;
    }

    public static String stats() { return "sections " + BUILT; }
}
