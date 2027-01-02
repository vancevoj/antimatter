package rip.antimatter.land;

import net.minecraft.profiler.Profiler;
import net.minecraft.util.BlockPos;
import net.minecraft.world.*;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.biome.WorldChunkManager;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.gen.*;
import net.minecraft.world.storage.WorldInfo;

import java.util.Arrays;
import java.util.concurrent.CancellationException;

/**
 * A private terrain step for a single worker. Never calls generateChunk, populate, or a live chunk provider.
 * No save handler or chunk storage exists here. Only vanilla world types are eligible.
 */
final class LandSeed implements LandStore.Maker {
    static final class Recipe {
        final long seed;
        final int dimension;
        final WorldType type;
        final String options;
        final boolean structures;
        final LandGrid<Ground> terrain = new LandGrid<>();
        final LandGrid<LandPlaces.Square> plans = new LandGrid<>();

        Recipe(long seed, int dimension, WorldType type, String options, boolean structures) {
            this.structures = structures;
            this.seed = seed;
            this.dimension = dimension;
            this.type = type;
            this.options = options == null ? "" : options;
        }

        boolean allowed() {
            return dimension >= -1 && dimension <= 1 && (type == WorldType.DEFAULT || type == WorldType.AMPLIFIED
                    || type == WorldType.LARGE_BIOMES || type == WorldType.FLAT);
        }
    }

    static final class Empty extends World {
        private final WorldChunkManager biomes;

        Empty(WorldInfo info, int dimension, FlatGeneratorInfo flat) {
            super(null, info, dimension == -1 ? new WorldProviderHell() : dimension == 1 ? new WorldProviderEnd()
                    : new WorldProviderSurface(), new Profiler(), true);
            biomes = flat != null ? new net.minecraft.world.biome.WorldChunkManagerHell(BiomeGenBase.getBiomeFromBiomeList(flat.getBiome(), BiomeGenBase.plains), .5f)
                    : dimension == 0 ? new WorldChunkManager(info.getSeed(), info.getTerrainType(), info.getGeneratorOptions()) : null;
        }

        @Override public long getSeed() { return worldInfo.getSeed(); }
        @Override public WorldChunkManager getWorldChunkManager() { return biomes; }
        @Override protected int getRenderDistanceChunks() { return 0; }
        @Override protected IChunkProvider createChunkProvider() { throw new UnsupportedOperationException(); }
        @Override protected boolean isChunkLoaded(int x, int z, boolean empty) { return false; }
    }

    private final int dimension;
    private final Empty scratch;
    private final ChunkProviderGenerate normal;
    private final LandRules rules;
    private final LandBlocks blocks = new LandBlocks();
    private final ChunkProviderHell hell;
    private final ChunkProviderEnd islands;
    private final FlatGeneratorInfo flat;
    LandLook looks;
    private final LandReader reader = new LandReader();
    private final LandWorld colors = new LandWorld();
    private final LandPlaces places;

    static final class Ground {
        final long[] columns;
        final BiomeGenBase[] biomes;
        volatile long[] preview;
        Ground(long[] columns, BiomeGenBase[] biomes) {
            this.columns = columns;
            this.biomes = biomes;
        }
    }

    private final LandGrid<Ground> recent;

    LandSeed(Recipe recipe) {
        recent = recipe.terrain;
        if (!recipe.allowed() || !LandWorker.isolated()) throw new IllegalStateException("No isolated terrain worker");
        dimension = recipe.dimension;
        WorldSettings settings = new WorldSettings(recipe.seed, WorldSettings.GameType.CREATIVE, false, false, recipe.type);
        WorldInfo info = new WorldInfo(settings.setWorldName(recipe.options), "Distant Land");
        flat = dimension == 0 && recipe.type == WorldType.FLAT ? FlatGeneratorInfo.createFlatGeneratorFromString(recipe.options) : null;
        scratch = new Empty(info, dimension, flat);
        places = dimension == 0 ? new LandPlaces(this, recipe, scratch, flat) : null;
        normal = dimension == 0 && flat == null ? new ChunkProviderGenerate(scratch, recipe.seed, false, recipe.options) : null;
        rules = normal == null ? null : new LandRules(scratch, normal);
        hell = dimension == -1 ? new ChunkProviderHell(scratch, false, recipe.seed) : null;
        islands = dimension == 1 ? new ChunkProviderEnd(scratch, recipe.seed) : null;
    }

    long[] chunk(int x, int z) {
        Ground g = terrain(x, z);
        if (places == null) return g.columns;
        if (g.preview == null) g.preview = places.paint(x, z, g);
        return g.preview;
    }

    long surface(int x, int z) {
        return terrain(x >> 4, z >> 4).columns[(z & 15) << 4 | (x & 15)];
    }

    Ground terrain(int x, int z) {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
        Ground cached = recent.get(x, z);
        if (cached != null) return cached;
        LandBlocks primer = blocks;
        primer.clear();
        BiomeGenBase[] biomes = new BiomeGenBase[256];
        if (normal != null) {
            normal.setBlocksInChunk(x, z, primer);
            biomes = scratch.getWorldChunkManager().getBiomeGenAt(biomes, x << 4, z << 4, 16, 16, false);
            rules.cover(x, z, primer, biomes);
            // What the game adds later: snow on cold ground, and ice on cold water.
            for (int i = 0; i < 256; i++) {
                int a = i & 15, b = i >> 4, y = primer.tops[i];
                while (y > 0 && primer.getBlockState(a, y, b).getBlock() == net.minecraft.init.Blocks.air) y--;
                net.minecraft.block.Block top = primer.getBlockState(a, y, b).getBlock();
                // Even on the highest mountain it is colder by less than a third.
                if (biomes[i].temperature > .48F || y == 0 || y == 255 || top == net.minecraft.init.Blocks.ice || biomes[i].getFloatTemperature(new BlockPos((x << 4) + a, y + 1, (z << 4) + b)) >= .15F) continue;
                if (top == net.minecraft.init.Blocks.water || top == net.minecraft.init.Blocks.flowing_water) primer.setBlockState(a, y, b, net.minecraft.init.Blocks.ice.getDefaultState());
                else primer.setBlockState(a, y + 1, b, net.minecraft.init.Blocks.snow_layer.getDefaultState());
            }
        } else if (hell != null) {
            hell.func_180515_a(x, z, primer);
            Arrays.fill(biomes, BiomeGenBase.hell);
        } else if (islands != null) {
            islands.func_180520_a(x, z, primer);
            Arrays.fill(biomes, BiomeGenBase.sky);
        } else {
            Arrays.fill(biomes, BiomeGenBase.getBiomeFromBiomeList(flat.getBiome(), BiomeGenBase.plains));
            for (FlatLayerInfo layer : flat.getFlatLayers()) {
                int end = Math.min(256, layer.getMinY() + layer.getLayerCount());
                for (int y = layer.getMinY(); y < end; y++)
                    for (int i = 0; i < 256; i++) primer.setBlockState(i & 15, y, i >> 4, layer.getLayerMaterial());
            }
        }
        long[] columns = new LandSample(x, z, dimension, primer, biomes, dimension == 0 ? primer.height() : 128, null).columns(colors, reader);
        Ground g = new Ground(columns, biomes);
        recent.put(x, z, g);
        return g;
    }

    @Override public void fill(long key, long[] columns) {
        long[] c = make(key, columns);
        if (c != columns) System.arraycopy(c, 0, columns, 0, columns.length);
    }

    @Override public long[] make(long key, long[] columns) {
        int level = LandKey.level(key), cell = 1 << level, width = 32 * cell;
        int x = LandKey.x(key) * width, z = LandKey.z(key) * width;
        // Sample the centre of a column. Keep the full stack of roofs and floors together.
        // Use a coarser grid on the horizon so a very large view can appear before its details.
        int stride = level <= 2 ? 1 : level == 3 ? 4 : 8;
        for (int j = 0; j < 32; j += stride) for (int i = 0; i < 32; i += stride) {
            int px = x + i * cell + stride * cell / 2, pz = z + j * cell + stride * cell / 2;
            long[] source = null;
            int sample = (pz & 15) << 4 | (px & 15);
            long preview = 0;
            for (int b = j; b < j + stride; b++) for (int a = i; a < i + stride; a++) {
                int at = b * 32 + a;
                if (columns[at] != 0) continue;
                if (source == null) {
                    if (level <= LandView.CUT_LEVEL || places == null) {
                        source = chunk(px >> 4, pz >> 4);
                        preview = source[sample];
                    } else {
                        Ground g = terrain(px >> 4, pz >> 4);
                        source = g.columns;
                        preview = places.distant(g, sample, px, pz, level);
                    }
                }
                columns = LandStack.copy(source, 256, sample, columns, 1024, at);
                columns[at] = preview;
            }
        }
        return columns;
    }
}
