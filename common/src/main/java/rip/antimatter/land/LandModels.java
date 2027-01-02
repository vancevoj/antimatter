package rip.antimatter.land;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.BiomeGenBase;

import java.util.Arrays;

/** What {@link LandClose} needs of this version of the game: its blocks, pictures and colors. */
abstract class LandModels implements IBlockAccess {
    /** Everything the game draws goes through one place here, so only the thread that draws can make models. */
    static final boolean ANYWHERE = false;
    static final int FULL = 1, STANDS = 2, CLEAR = 4, LIQUID = 8, BORROWS = 16, DRAWN = 32, KNOWN = 1 << 16;
    /** What is known of a block, its {@link LandKind} from the ninth bit on. */
    private static final int[] BLOCKS = new int[1 << 16];
    private static final int CHEST = 22;

    private final RenderBlocks game = new RenderBlocks(this);
    /** Corners and the part they are for, in their order. */
    private int[] runs = new int[1024];
    private int count;
    LandClose at;

    static LandModels make() {
        return new LandSight();
    }

    /** The settings may have changed what a block is like. */
    static void forget() {
        Arrays.fill(BLOCKS, 0);
    }

    private static Block block(int code) {
        Block b = Block.getBlockById(code >> 4);
        return b == null ? Blocks.air : b;
    }

    static int of(char code) {
        int known = BLOCKS[code];
        return known != 0 ? known : (BLOCKS[code] = look(code));
    }

    private static int look(char code) {
        Block b = block(code);
        Material m = b.getMaterial();
        int type = b.getRenderType(), is = KNOWN, kind;
        if (b.isOpaqueCube() && b.renderAsNormalBlock()) is |= FULL;
        if (m.blocksMovement()) is |= STANDS;
        if (b.getRenderBlockPass() == 1) is |= CLEAR;
        if (m.isLiquid()) is |= LIQUID;
        if (b.getUseNeighborBrightness()) is |= BORROWS;
        if (type >= 0 && type != CHEST && m != Material.air) is |= DRAWN;
        if (m == Material.water) kind = LandKind.WATER;
        else if (m == Material.lava) kind = LandKind.LAVA;
        else if (b.getLightValue() >= 10) kind = LandKind.ILLUMINATED;
        else if (m == Material.leaves) kind = LandKind.LEAVES;
        else if (m == Material.plants || m == Material.vine) kind = 16;
        else if (b == Blocks.grass) kind = LandKind.GRASS;
        else if (m == Material.wood) kind = LandKind.WOOD;
        else if (m == Material.snow || m == Material.craftedSnow) kind = LandKind.SNOW;
        else if (m == Material.sand) kind = LandKind.SAND;
        else kind = m == Material.ground ? LandKind.DIRT : LandKind.STONE;
        return is | kind << 8;
    }

    /** The middle of a picture without holes. */
    static float[] plain() {
        TextureAtlasSprite s = Minecraft.getMinecraft().getTextureMapBlocks().getAtlasSprite("stone");
        return new float[]{(s.getMinU() + s.getMaxU()) / 2, (s.getMinV() + s.getMaxV()) / 2};
    }

    /** From here on models are made for this piece, measured from its corner. */
    void begin(LandClose piece, int x, int z) {
        at = piece;
        count = 0;
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setTranslation(-x, 0, -z);
    }

    /** How many faces it has. Solid ones are in part 0, those light goes through in part 1. */
    int block(int x, int y, int z, char code, int part) {
        Tessellator t = Tessellator.instance;
        int before = t.vertexCount;
        game.renderBlockByRenderType(block(code), x, y, z);
        int n = t.vertexCount - before;
        if (n == 0) return 0;
        if (count == runs.length) runs = Arrays.copyOf(runs, count * 2);
        runs[count++] = n << 1 | part;
        return n >> 2;
    }

    /** Time to hand over what is there: the game draws it by itself when its buffer is full. */
    boolean full() {
        return Tessellator.instance.vertexCount > 1 << 15;
    }

    /** Gives the piece what was made since {@link #begin}. */
    void end() {
        Tessellator t = Tessellator.instance;
        int[] from = t.rawBuffer;
        for (int i = 0, p = 0; i < count; i++) {
            int corners = runs[i] >> 1, part = runs[i] & 1;
            int[] to = at.room(part, corners);
            for (int k = 0, q = at.used(part); k < corners; k++, p += 8, q += LandClose.WORDS) {
                to[q] = from[p];
                to[q + 1] = from[p + 1];
                to[q + 2] = from[p + 2];
                to[q + 3] = from[p + 5];
                to[q + 4] = from[p + 3];
                to[q + 5] = from[p + 4];
                to[q + 6] = from[p + 7];
            }
            at.add(part, corners);
        }
        stop();
    }

    /** Nothing of it is drawn. */
    void stop() {
        Tessellator t = Tessellator.instance;
        t.isDrawing = false;
        t.reset();
        t.setTranslation(0, 0, 0);
        at = null;
    }

    // ---- the piece as the game wants to see it

    @Override public Block getBlock(int x, int y, int z) { return block(at.block(x, y, z)); }
    @Override public int getBlockMetadata(int x, int y, int z) { return at.block(x, y, z) & 15; }
    @Override public TileEntity getTileEntity(int x, int y, int z) { return null; }
    @Override public int getLightBrightnessForSkyBlocks(int x, int y, int z, int least) { return at.light(x, y, z, least); }
    @Override public boolean isAirBlock(int x, int y, int z) { return getBlock(x, y, z).getMaterial() == Material.air; }
    @Override public int getHeight() { return 256; }
    @Override public boolean extendedLevelsInChunkCache() { return false; }
    @Override public int isBlockProvidingPowerTo(int x, int y, int z, int side) { return 0; }

    @Override public BiomeGenBase getBiomeGenForCoords(int x, int z) {
        int id = at.biome(x, z);
        BiomeGenBase b = id < 0 ? null : BiomeGenBase.getBiomeGenArray()[id];
        return b == null ? BiomeGenBase.plains : b;
    }
}
