package ee.vance.antimatter.worldgen.region;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.blockscan.BlockScanUtils;
import net.minecraft.world.level.blockscan.BlockStateConsumer;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;

import java.util.function.Predicate;

/**
 * Finds the few blocks of a whole section that count (light sources of a new chunk, places of villagers): the palette is
 * asked once, then rows of sixteen blocks without any of them are passed over at once. Same blocks in the same order.
 */
public final class Scan {
    private static final long ONES = 0x1111111111111111L, TOPS = 0x8888888888888888L;

    private Scan() {
    }

    public static boolean section(LevelChunkSection section, BlockPos origin, Predicate<BlockState> wanted, BlockStateConsumer to) {
        var data = section.states.data;
        Palette<BlockState> palette = data.palette();
        if (data.storage().getBits() != 4) return BlockScanUtils.findBlocksInSection(section, origin, 0, 0, 0, 15, 15, 15, wanted, to);
        int ids = 0;
        for (int p = palette.getSize() - 1; p >= 0; p--) if (wanted.test(palette.valueFor(p))) ids |= 1 << p;
        if (ids == 0) return false;
        long[] words = data.storage().getRaw();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 256; i++) {
            long row = words[i], hit = 0;
            for (int c = ids; c != 0; c &= c - 1) {
                long t = row ^ ONES * Integer.numberOfTrailingZeros(c);
                hit |= t - ONES & ~t & TOPS; // set where a block is this one, now and then also right above such a place
            }
            for (; hit != 0; hit &= hit - 1) {
                int x = Long.numberOfTrailingZeros(hit) >> 2, id = (int) (row >>> (x << 2)) & 15;
                if ((ids >> id & 1) != 0 && to.apply(pos.setWithOffset(origin, x, i >> 4, i & 15), palette.valueFor(id)).shouldAbort()) return true;
            }
        }
        return false;
    }
}
