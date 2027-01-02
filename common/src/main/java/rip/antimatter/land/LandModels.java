package rip.antimatter.land;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.init.Biomes;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumBlockRenderType;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.WorldType;
import net.minecraft.world.biome.Biome;

import java.nio.IntBuffer;
import java.util.Arrays;

/** What {@link LandClose} needs of this version of the game: its models, pictures and colors. One for each worker. */
final class LandModels implements IBlockAccess {
    /** The game makes its models on any thread. */
    static final boolean ANYWHERE = true;
    static final int FULL = 1, STANDS = 2, CLEAR = 4, LIQUID = 8, BORROWS = 16, DRAWN = 32, KNOWN = 1 << 16;
    /** What is known of a block, its {@link LandKind} from the ninth bit on. */
    private static final int[] BLOCKS = new int[1 << 16];

    private final BlockRendererDispatcher game = Minecraft.getMinecraft().getBlockRendererDispatcher();
    private final BufferBuilder[] out = {new BufferBuilder(SIZE), new BufferBuilder(SIZE)};
    private LandClose at;
    /** In numbers of four bytes. The game's buffer does not grow for water. */
    private static final int SIZE = 1 << 17;

    static LandModels make() {
        return new LandModels();
    }

    /** The settings may have changed what a block is like. */
    static void forget() {
        Arrays.fill(BLOCKS, 0);
    }

    private static IBlockState state(int code) {
        IBlockState s = Block.BLOCK_STATE_IDS.getByValue(code);
        return s == null ? Blocks.AIR.getDefaultState() : s;
    }

    static int of(char code) {
        int known = BLOCKS[code];
        return known != 0 ? known : (BLOCKS[code] = look(code));
    }

    private static int look(char code) {
        IBlockState s = state(code);
        Block b = s.getBlock();
        Material m = s.getMaterial();
        EnumBlockRenderType type = s.getRenderType();
        int is = KNOWN, kind;
        if (s.isOpaqueCube() && s.isFullCube()) is |= FULL;
        if (m.blocksMovement()) is |= STANDS;
        if (b.getRenderLayer() == BlockRenderLayer.TRANSLUCENT) is |= CLEAR;
        if (m.isLiquid()) is |= LIQUID;
        if (s.useNeighborBrightness()) is |= BORROWS;
        if (type == EnumBlockRenderType.LIQUID || type == EnumBlockRenderType.MODEL) is |= DRAWN;
        if (m == Material.WATER) kind = LandKind.WATER;
        else if (m == Material.LAVA) kind = LandKind.LAVA;
        else if (s.getLightValue() >= 10) kind = LandKind.ILLUMINATED;
        else if (m == Material.LEAVES) kind = LandKind.LEAVES;
        else if (m == Material.PLANTS || m == Material.VINE) kind = 16;
        else if (b == Blocks.GRASS) kind = LandKind.GRASS;
        else if (m == Material.WOOD) kind = LandKind.WOOD;
        else if (m == Material.SNOW || m == Material.CRAFTED_SNOW) kind = LandKind.SNOW;
        else if (m == Material.SAND) kind = LandKind.SAND;
        else kind = m == Material.GROUND ? LandKind.DIRT : LandKind.STONE;
        return is | kind << 8;
    }

    /** The middle of a picture without holes. */
    static float[] plain() {
        TextureAtlasSprite s = Minecraft.getMinecraft().getTextureMapBlocks().getAtlasSprite("minecraft:blocks/stone");
        return new float[]{(s.getMinU() + s.getMaxU()) / 2, (s.getMinV() + s.getMaxV()) / 2};
    }

    /** From here on models are made for this piece, measured from its corner. */
    void begin(LandClose piece, int x, int z) {
        at = piece;
        for (BufferBuilder r : out) {
            r.reset();
            r.begin(7, DefaultVertexFormats.BLOCK);
            r.setTranslation(-x, 0, -z);
        }
    }

    /** How many faces it has. Solid ones are in part 0, those light goes through in part 1. */
    int block(int x, int y, int z, char code, int part) {
        BufferBuilder to = out[part];
        int before = to.getVertexCount();
        game.renderBlock(state(code), new BlockPos(x, y, z), this, to);
        return to.getVertexCount() - before >> 2;
    }

    /** Time to hand over what is there. */
    boolean full() {
        return Math.max(out[0].getVertexCount(), out[1].getVertexCount()) * 7 > SIZE / 2;
    }

    /** Gives the piece what was made since {@link #begin}. */
    void end() {
        for (int part = 0; part < 2; part++) {
            BufferBuilder r = out[part];
            r.finishDrawing();
            r.setTranslation(0, 0, 0);
            int corners = r.getVertexCount();
            IntBuffer from = r.getByteBuffer().asIntBuffer();
            int[] to = at.room(part, corners);
            int place = at.used(part);
            for (int i = 0; i < corners; i++) from.get(to, place + i * LandClose.WORDS, 7);
            at.add(part, corners);
            r.reset();
        }
        at = null;
    }

    /** After an error: nothing is kept. */
    void stop() {
        for (BufferBuilder r : out) {
            try {
                r.finishDrawing();
            } catch (RuntimeException idle) {
                // It was not in use.
            }
            r.setTranslation(0, 0, 0);
            r.reset();
        }
        at = null;
    }

    // ---- the piece as the game wants to see it

    @Override public TileEntity getTileEntity(BlockPos pos) { return null; }
    @Override public IBlockState getBlockState(BlockPos pos) { return state(at.block(pos.getX(), pos.getY(), pos.getZ())); }
    @Override public boolean isAirBlock(BlockPos pos) { return getBlockState(pos).getMaterial() == Material.AIR; }
    @Override public int getStrongPower(BlockPos pos, EnumFacing side) { return 0; }
    @Override public WorldType getWorldType() { return WorldType.DEFAULT; }
    /** Forge asks for this one. */
    public boolean isSideSolid(BlockPos pos, EnumFacing side, boolean unknown) { return (of(at.block(pos.getX(), pos.getY(), pos.getZ())) & FULL) != 0; }

    @Override public Biome getBiome(BlockPos pos) {
        int id = at.biome(pos.getX(), pos.getZ());
        return id < 0 ? Biomes.PLAINS : Biome.getBiome(id, Biomes.PLAINS);
    }

    @Override public int getCombinedLight(BlockPos pos, int least) {
        return at.light(pos.getX(), pos.getY(), pos.getZ(), least);
    }
}
