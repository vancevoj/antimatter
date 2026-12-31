package ee.vance.antimatter.worldgen.region;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Set;

/**
 * First height maps of a chunk (Heightmap.primeHeightmaps) from the packed words of its sections: every block of the
 * palette is asked once per map, then whole rows of sixteen blocks are passed over until all 256 columns are found.
 */
public final class Heights {
    private Heights() {
    }

    public static void prime(ChunkAccess chunk, Set<Heightmap.Types> types) {
        int n = types.size(), i = 0;
        Heightmap[] maps = new Heightmap[n];
        for (Heightmap.Types t : types) maps[i++] = chunk.getOrCreateHeightmapUnprimed(t);
        int[] open = new int[n * 16]; // columns without a height yet, a row of sixteen in each number
        java.util.Arrays.fill(open, 0xFFFF);
        int left = n * 256, minY = chunk.getMinY();
        for (int s = chunk.getHighestFilledSectionIndex(); s >= 0 && left > 0; s--) {
            LevelChunkSection section = chunk.getSection(s);
            if (section.hasOnlyAir()) continue;
            var data = section.states.data;
            Palette<BlockState> palette = data.palette();
            int bits = data.storage().getBits(), base = minY + (s << 4) + 1;
            if (bits > 4) {
                left -= slow(section, maps, open, base);
                continue;
            }
            int[] solid = new int[n]; // per map: which entries of the palette count
            int any = 0;
            for (int p = palette.getSize() - 1; p >= 0; p--) {
                BlockState state = palette.valueFor(p);
                if (!state.is(Blocks.AIR)) for (int m = 0; m < n; m++) if (maps[m].isOpaque.test(state)) solid[m] |= 1 << p;
            }
            for (int m = 0; m < n; m++) any |= solid[m];
            if (any == 0) continue;
            long[] words = bits == 0 ? null : data.storage().getRaw();
            for (int y = 15; y >= 0 && left > 0; y--) {
                for (int z = 0; z < 16; z++) {
                    int wanted = 0;
                    for (int m = 0; m < n; m++) wanted |= open[m << 4 | z];
                    if (wanted == 0) continue;
                    long row = words == null ? 0 : words[y << 4 | z];
                    if (row == 0 && (any & 1) == 0) continue;
                    for (int c = wanted; c != 0; c &= c - 1) {
                        int x = Integer.numberOfTrailingZeros(c), id = 1 << (int) (row >>> (x << 2) & 15);
                        if ((any & id) == 0) continue;
                        for (int m = 0; m < n; m++) {
                            if ((solid[m] & id) != 0 && (open[m << 4 | z] & 1 << x) != 0) {
                                open[m << 4 | z] &= ~(1 << x);
                                maps[m].setHeight(x, z, base + y);
                                left--;
                            }
                        }
                    }
                }
            }
        }
    }

    private static int slow(LevelChunkSection section, Heightmap[] maps, int[] open, int base) {
        int found = 0;
        for (int y = 15; y >= 0; y--) {
            for (int z = 0; z < 16; z++) {
                int wanted = 0;
                for (int m = 0; m < maps.length; m++) wanted |= open[m << 4 | z];
                for (int c = wanted; c != 0; c &= c - 1) {
                    int x = Integer.numberOfTrailingZeros(c);
                    BlockState state = section.getBlockState(x, y, z);
                    if (state.is(Blocks.AIR)) continue;
                    for (int m = 0; m < maps.length; m++) {
                        if ((open[m << 4 | z] & 1 << x) != 0 && maps[m].isOpaque.test(state)) {
                            open[m << 4 | z] &= ~(1 << x);
                            maps[m].setHeight(x, z, base + y);
                            found++;
                        }
                    }
                }
            }
        }
        return found;
    }
}
