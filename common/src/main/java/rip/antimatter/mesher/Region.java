package rip.antimatter.mesher;

import net.minecraft.block.Block;
import net.minecraft.block.BlockSlab;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.*;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.*;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import java.util.Arrays;
import java.util.IdentityHashMap;

/**
 * A section and two blocks around it, copied out of the world into plain arrays. Answers everything the game's ChunkCache answers, with the
 * same results; what lies further away goes to that. One per thread, used again and again.
 */
// Forge has extra interface methods supplied by ForgeRegion.
public abstract class Region implements IBlockAccess {
    static final int EDGE = 2, SIDE = 16 + EDGE * 2, LAYER = SIDE * SIDE, CELLS = SIDE * LAYER;
    private static final IBlockState AIR = Blocks.AIR.getDefaultState();

    /** x + SIDE * (z + SIDE * y), counted from the corner. */
    final IBlockState[] state = new IBlockState[CELLS];
    final Traits[] traits = new Traits[CELLS];
    /** Sky light in the upper half, block light in the lower, as stored. */
    private final byte[] raw = new byte[CELLS];
    /** What getCombinedLight says without a light of its own; -1: not asked yet. */
    private final int[] light = new int[CELLS];
    int x0, y0, z0;
    ChunkCache far;
    private boolean sky;

    static int at(int x, int y, int z) { return x + SIDE * (z + SIDE * y); }

    /** Use the same snapshot taken on the client thread, without opening ChunkCache itself. */
    public static final class View extends ChunkCache {
        public View(World w, BlockPos from, BlockPos to, int edge) { super(w, from, to, edge); }
        boolean sky() { return world.provider.hasSkyLight(); }
        Chunk chunk(int cx, int cz) { return chunkArray[cx - chunkX][cz - chunkZ]; }
    }

    /** x, y, z: the low corner of the section. */
    void load(View c, int x, int y, int z) {
        far = c;
        x0 = x - EDGE;
        y0 = y - EDGE;
        z0 = z - EDGE;
        sky = c.sky();
        Arrays.fill(light, -1);
        for (int cx = x0 >> 4; cx <= x0 + SIDE - 1 >> 4; cx++) for (int cz = z0 >> 4; cz <= z0 + SIDE - 1 >> 4; cz++) {
            Chunk k = c.chunk(cx, cz);
            int fx = Math.max(x0, cx << 4), tx = Math.min(x0 + SIDE, (cx << 4) + 16), fz = Math.max(z0, cz << 4), tz = Math.min(z0 + SIDE, (cz << 4) + 16);
            ExtendedBlockStorage[] all = k == null ? null : k.getBlockStorageArray();
            for (int sy = y0 >> 4; sy <= y0 + SIDE - 1 >> 4; sy++) {
                int fy = Math.max(y0, sy << 4), ty = Math.min(y0 + SIDE, (sy << 4) + 16);
                ExtendedBlockStorage s = all == null || sy < 0 || sy >= all.length ? Chunk.NULL_BLOCK_STORAGE : all[sy];
                if (s == Chunk.NULL_BLOCK_STORAGE) empty(k, sy, fx, tx, fy, ty, fz, tz); else copy(s, fx, tx, fy, ty, fz, tz);
            }
        }
    }

    private void empty(Chunk k, int sy, int fx, int tx, int fy, int ty, int fz, int tz) {
        boolean outside = sy < 0 || sy > 15;
        Traits air = of(AIR);
        int[] tops = k == null ? null : k.getHeightMap();
        for (int y = fy; y < ty; y++) for (int z = fz; z < tz; z++) {
            int i = at(fx - x0, y - y0, z - z0);
            for (int x = fx; x < tx; x++, i++) {
                state[i] = AIR;
                traits[i] = air;
                // no storage: full sky light above the ground, none below. Outside the world: always the normal value
                raw[i] = (byte) (sky && (outside || tops != null && y >= tops[(z & 15) << 4 | x & 15]) ? 0xF0 : 0);
            }
        }
    }

    private void copy(ExtendedBlockStorage s, int fx, int tx, int fy, int ty, int fz, int tz) {
        BlockStateContainer d = s.getData();
        NibbleArray blocks = s.getBlockLight(), skies = sky ? s.getSkyLight() : null;
        byte[] b = blocks.getData(), k = skies == null ? null : skies.getData();
        IBlockState[] cached = tx-fx==16 && ty-fy==16 && tz-fz==16 ? Snapshots.cells(d) : null;
        IBlockState last = null;
        Traits t = null;
        for (int y = fy; y < ty; y++) for (int z = fz; z < tz; z++) {
            int i = at(fx - x0, y - y0, z - z0), from = (y & 15) << 8 | (z & 15) << 4 | fx & 15;
            for (int x = fx; x < tx; x++, i++, from++) {
                IBlockState n = cached==null ? d.get(x & 15, y & 15, z & 15) : cached[from];
                if (n != last) t = of(last = n);
                state[i] = n;
                traits[i] = t;
                int half = from >> 1, shift = (from & 1) << 2;
                raw[i] = (byte) (b[half] >> shift & 15 | (k == null ? 0 : (k[half] >> shift & 15) << 4));
            }
        }
    }

    private int cell(BlockPos p) {
        int x = p.getX() - x0, y = p.getY() - y0, z = p.getZ() - z0;
        return (x | y | z) >= 0 && x < SIDE && y < SIDE && z < SIDE ? at(x, y, z) : -1;
    }

    /** getCombinedLight(pos, 0) for a cell that is at least one away from the edge. */
    int light(int i) {
        int l = light[i];
        if (l >= 0) return l;
        if (traits[i].nearLight) {
            int x = i % SIDE, z = i / SIDE % SIDE, y = i / LAYER, s = 0, b = 0;
            if (x == 0 || y == 0 || z == 0 || x == SIDE - 1 || y == SIDE - 1 || z == SIDE - 1) return light[i] = far.getCombinedLight(new BlockPos(x0 + x, y0 + y, z0 + z), 0);
            for (int d : AROUND) {
                int r = raw[i + d];
                s = Math.max(s, r & 0xF0);
                b = Math.max(b, r & 15);
            }
            l = s << 16 | b << 4;
        } else {
            int r = raw[i];
            l = (r & 0xF0) << 16 | (r & 15) << 4;
        }
        return light[i] = l;
    }

    static final int[] AROUND = {-LAYER, LAYER, -SIDE, SIDE, -1, 1}; // D U N S W E

    // ---- what the game's blocks ask

    @Override public IBlockState getBlockState(BlockPos p) {
        int i = cell(p);
        return i >= 0 ? state[i] : far.getBlockState(p);
    }

    @Override public int getCombinedLight(BlockPos p, int least) {
        int x = p.getX() - x0, y = p.getY() - y0, z = p.getZ() - z0;
        if (x < 1 || y < 1 || z < 1 || x >= SIDE - 1 || y >= SIDE - 1 || z >= SIDE - 1) return far.getCombinedLight(p, least);
        int l = light(at(x, y, z)), b = l >> 4 & 15;
        return b >= least ? l : l & 0xF00000 | least << 4;
    }

    @Override public boolean isAirBlock(BlockPos p) { return getBlockState(p).getMaterial() == Material.AIR; }
    @Override public TileEntity getTileEntity(BlockPos p) { return far.getTileEntity(p); }
    TileEntity tileEntity(BlockPos p) { return far.getTileEntity(p, Chunk.EnumCreateEntityType.CHECK); }
    @Override public Biome getBiome(BlockPos p) { return far.getBiome(p); }
    @Override public int getStrongPower(BlockPos p, EnumFacing side) { return getBlockState(p).getStrongPower(this, p, side); }
    @Override public WorldType getWorldType() { return far.getWorldType(); }

    boolean dark(int i) { return sky && raw[i] == 0; }
    void clear() { far = null; }

    // Each client builder owns its model cache. No fields are attached to game block states.
    private final IdentityHashMap<IBlockState, Traits> byState = new IdentityHashMap<IBlockState, Traits>();

    Traits of(IBlockState state) {
        Traits t = byState.get(state);
        if (t == null || t.made != Traits.current) byState.put(state, t = new Traits(state));
        return t;
    }

    /** What does not depend on where a block is, once per state. */
    public static final class Traits {
        final IBlockState state;
        final EnumBlockRenderType type;
        final int layer, glow;
        final boolean none, opaque, clear, nearLight, tile, slab, plain, fullCube, actual;
        final float shade;
        /** Uses the common rule for which sides are hidden. */
        final boolean cube;
        final Block.EnumOffsetType offset;

        /** Another number after every change of the graphics setting: leaves are solid or not by it. */
        public static volatile int current;
        public final int made = current;

        public Traits(IBlockState s) {
            Block b = s.getBlock();
            state = s;
            type = s.getRenderType();
            none = b.getDefaultState().getRenderType() == EnumBlockRenderType.INVISIBLE;
            layer = b.getRenderLayer().ordinal();
            glow = s.getLightValue();
            opaque = s.isOpaqueCube();
            clear = s.isTranslucent();
            nearLight = s.useNeighborBrightness();
            tile = b.hasTileEntity();
            slab = b instanceof BlockSlab;
            fullCube = s.isFullCube();
            shade = s.getAmbientOcclusionLightValue();
            offset = b.getOffsetType();
            actual = Rules.own(b, "actual");
            plain = !Rules.own(b, "light");
            cube = !Rules.own(b, "side");
        }

        private Object models;
        private boolean faces;

        /** Whether its model has nothing but faces that vanish behind a neighbour. now: changes when the models are loaded again. */
        boolean onlyFaces(Object now, BlockRendererDispatcher d) {
            if (models == now) return faces;
            IBakedModel m = d.getModelForState(state);
            faces = !actual && m.getClass() == SimpleBakedModel.class && m.getQuads(state, null, 0).isEmpty();
            models = now;
            return faces;
        }
    }
}
