package rip.antimatter.land;

import net.minecraft.block.state.IBlockState;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.init.Blocks;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkPrimer;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

/** An immutable view for the reader. The observed path copies only occupied sections, on the client. */
final class LandSample implements LandReader.Source {
    private static final IBlockState AIR = Blocks.air.getDefaultState();
    final int x, z, dimension;
    private final ChunkPrimer primer;
    private final BiomeGenBase[] biomes;
    private final int height;
    private final byte[][] lamps;
    private final IBlockState[][] observed;

    private LandWorld colors;
    private int sea = 63;

    LandSample(int x, int z, int dimension, ChunkPrimer primer, BiomeGenBase[] biomes, int height, byte[][] lamps) {
        this(x, z, dimension, primer, biomes, height, lamps, null);
    }

    private LandSample(int x, int z, int dimension, ChunkPrimer primer, BiomeGenBase[] biomes, int height,
                       byte[][] lamps, IBlockState[][] observed) {
        this.observed = observed;
        this.x = x;
        this.z = z;
        this.dimension = dimension;
        this.primer = primer;
        this.biomes = biomes;
        this.height = height;
        this.lamps = lamps;
    }

    static LandSample seen(Chunk chunk, int dimension) {
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
        IBlockState[][] observed = new IBlockState[sections.length][];
        byte[][] lamps = new byte[sections.length][];
        int top = 0;
        for (int s = 0; s < sections.length; s++) {
            ExtendedBlockStorage section = sections[s];
            if (section == null || section.isEmpty()) continue;
            top = (s + 1) << 4;
            if (section.getBlocklightArray() != null) lamps[s] = section.getBlocklightArray().getData().clone();
            // The mesher publishes an immutable array for this section revision.
            // Without one, copy in storage order. The worker never reads a live section.
            IBlockState[] cells = rip.antimatter.mesher.Snapshots.cells(section);
            if (cells == null) {
                cells = new IBlockState[4096];
                for (int i = 0; i < cells.length; i++)
                    cells[i] = section.get(i & 15, i >> 8, (i >> 4) & 15);
            }
            observed[s] = cells;
        }
        BiomeGenBase[] biomes = new BiomeGenBase[256];
        byte[] ids = chunk.getBiomeArray();
        for (int i = 0; i < biomes.length; i++) biomes[i] = BiomeGenBase.getBiomeFromBiomeList(ids[i] & 255, BiomeGenBase.plains);
        return new LandSample(chunk.xPosition, chunk.zPosition, dimension, null, biomes, top, lamps, observed);
    }

    long[] columns(LandWorld colors, LandReader reader) {
        this.colors = colors;
        int max = Math.min(255, height - 1);
        if (dimension == -1) {
            // Start at the ceiling. The reader keeps the two widest passages
            // below it, including both sides of each shelf.
            max = Math.min(max, 127);
            sea = 32;
        }
        for (int i = 0; i < 256; i++) {
            int x = i & 15, z = i >> 4, y = max;
            reader.kinds[i] = biomes[i] != null ? biomes[i] : BiomeGenBase.plains;
            while (y >= 0 && at(x, y, z).getBlock() == Blocks.air) y--;
            reader.tops[i] = y;
        }
        if (!reader.read(this, x << 4, z << 4, 0)) throw new IllegalStateException("Unknown land colour");
        if (observed != null && dimension == 0) {
            // Preserve actual plant positions. A bare lawn stays bare after the next visit.
            for (int i = 0; i < 256; i++) {
                long col = reader.columns[i];
                if (LandColumn.kind(col) != LandColumn.GROUND || !LandColumn.grassy(col)) continue;
                int a = i & 15, b = i >> 4, y = LandColumn.top(col);
                IBlockState state = at(a, y, b);
                net.minecraft.block.Block block = state.getBlock();
                int plant;
                if (block == Blocks.yellow_flower) plant = LandPlants.YELLOW;
                else if (block == Blocks.tallgrass || block == Blocks.double_plant || block == Blocks.red_flower) {
                    int data = block.getMetaFromState(state);
                    if (block == Blocks.tallgrass) plant = data == 2 ? LandPlants.FERN : LandPlants.GRASS;
                    else if (block == Blocks.double_plant) plant = LandPlants.doublePlant(data);
                    else plant = LandPlants.POPPY + Math.min(data, 8);
                } else continue;
                reader.columns[i] = LandPlants.set(col, plant);
            }
        }
        return reader.columns;
    }

    @Override public IBlockState at(int x, int y, int z) {
        if (y < 0 || y >= height) return AIR;
        if (observed == null) return primer.getBlockState(x & 15, y, z & 15);
        IBlockState[] cells = observed[y >> 4];
        return cells == null ? AIR : cells[(y & 15) << 8 | (z & 15) << 4 | (x & 15)];
    }

    void learn(LandLook look, long[] columns) {
        String[] names = new String[256];
        for (int i = 0; i < names.length; i++) names[i] = Integer.toString(biomes[i].biomeID);
        look.learn(columns, names);
    }

    @Override public int sea() { return sea; }
    @Override public boolean enclosed() { return dimension == -1; }
    @Override public int lowest() { return 0; }
    @Override public LandWorld.Paint paint(IBlockState s) { return colors.paint(s); }

    @Override public int light(int x, int y, int z) {
        if (lamps == null || y < 0 || y >= height) return 0;
        byte[] data = lamps[y >> 4];
        if (data == null) return 0;
        return data[(y & 15) << 7 | (z & 15) << 3 | (x & 15) >> 1] >> ((x & 1) << 2) & 15;
    }
}
