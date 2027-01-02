package rip.antimatter.terrain;

import rip.antimatter.core.Feature;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.World;
import net.minecraft.world.chunk.EmptyChunk;

/** RenderBlocks averages four water heights at every corner. The client's
 * missing neighbour otherwise pulls a flat lake down below the distant plane. */
public final class WaterCache extends ChunkCache {
    private final World client;
    private final int left, back;

    public static ChunkCache forSection(World world, int x, int y, int z, int x1, int y1, int z1, int pad) {
        if (!Feature.DISTANT_LAND.on() || y + pad > 62 || !world.isRemote || pad != 1)
            return new ChunkCache(world, x, y, z, x1, y1, z1, pad);
        return new WaterCache(world, x, y, z, x1, y1, z1, pad);
    }

    /** Where a lake may go on into a chunk that is not there. What the game sees of its neighbours there is not what is in the world. */
    public static boolean edge(World world, int x, int y, int z) {
        if (!Feature.DISTANT_LAND.on() || y > 62) return false;
        for (int i = 0; i < 9; i++)
            if (i != 4 && world.getChunkFromChunkCoords((x >> 4) + i % 3 - 1, (z >> 4) + i / 3 - 1) instanceof EmptyChunk) return true;
        return false;
    }

    private WaterCache(World world, int x, int y, int z, int x1, int y1, int z1, int pad) {
        super(world, x, y, z, x1, y1, z1, pad);
        client = world;
        left = x + pad;
        back = z + pad;
    }

    @Override public Block getBlock(int x, int y, int z) {
        Block block = super.getBlock(x, y, z);
        if (block != Blocks.air || y > 62 || y < 0) return block;
        int dx = x == left - 1 ? 1 : x == left + 16 ? -1 : 0;
        int dz = z == back - 1 ? 1 : z == back + 16 ? -1 : 0;
        // Only extend two adjacent source blocks into the one-block render border.
        // Never cover a real shore or a flowing edge, or put water in the world.
        if ((dx != 0 || dz != 0) && still(x + dx, y, z + dz) && still(x + 2 * dx, y, z + 2 * dz)
                && client.getChunkFromChunkCoords(x >> 4, z >> 4) instanceof EmptyChunk) return Blocks.water;
        return block;
    }

    private boolean still(int x, int y, int z) {
        return super.getBlock(x, y, z) == Blocks.water && super.getBlockMetadata(x, y, z) == 0;
    }
}
