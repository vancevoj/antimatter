package rip.antimatter.land;

import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.world.chunk.ChunkPrimer;

import java.util.Arrays;

/** The blocks of one chunk while its land is computed. The game's own class looks up a number for every block it takes or gives. This one holds the blocks, and knows how high they reach. */
final class LandBlocks extends ChunkPrimer {
    private static final IBlockState AIR = Blocks.air.getDefaultState();
    private final IBlockState[] cells = new IBlockState[1 << 16];
    /** The highest block of every column that is not air, z first. */
    final int[] tops = new int[256];

    LandBlocks() {
        clear();
    }

    void clear() {
        Arrays.fill(cells, AIR);
        Arrays.fill(tops, 0);
    }

    /** One more than the highest of all. */
    int height() {
        int most = 0;
        for (int y : tops) most = Math.max(most, y);
        return Math.min(256, most + 1);
    }

    @Override public IBlockState getBlockState(int x, int y, int z) { return cells[x << 12 | z << 8 | y]; }
    @Override public IBlockState getBlockState(int index) { return cells[index]; }

    @Override public void setBlockState(int x, int y, int z, IBlockState state) {
        if (state == null) state = AIR; // some rules of biomes say it like that
        cells[x << 12 | z << 8 | y] = state;
        if (state != AIR && y > tops[z << 4 | x]) tops[z << 4 | x] = y;
    }

    @Override public void setBlockState(int index, IBlockState state) { setBlockState(index >> 12, index & 255, index >> 8 & 15, state); }
}
