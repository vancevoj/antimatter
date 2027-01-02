package rip.antimatter.land;

import net.minecraft.profiler.Profiler;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.world.*;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.gen.*;
import net.minecraft.world.storage.SaveHandlerMP;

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
        Empty(WorldSettings settings, int dimension) {
            // Use the constructor that installs the given settings without opening or initializing any save.
            super(new SaveHandlerMP(), "Distant Land", dimension == -1 ? new WorldProviderHell()
                    : dimension == 1 ? new WorldProviderEnd() : new WorldProviderSurface(), settings, new Profiler());
            isRemote = true;
            // Forge postpones this step until the world opens its save. We never open one.
            if (provider.worldChunkMgr == null) provider.registerWorld(this);
        }

        @Override public long getSeed() { return worldInfo.getSeed(); }
        @Override protected int getRenderDistanceChunks() { return 0; }
        @Override protected IChunkProvider createChunkProvider() { return null; }
        @Override public net.minecraft.entity.Entity getEntityByID(int id) { return null; }
    }

    private final int dimension;
    private final Empty scratch;
    private final ChunkProviderGenerate normal;
    private final LandRules rules;
    /** Of the chunk that is computed now. */
    private final Block[] blocks = new Block[1 << 16];
    private final byte[] surfaces = new byte[1 << 16];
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
        settings.setWorldName(recipe.options);
        flat = dimension == 0 && recipe.type == WorldType.FLAT ? FlatGeneratorInfo.createFlatGeneratorFromString(recipe.options) : null;
        scratch = new Empty(settings, dimension);
        places = dimension == 0 ? new LandPlaces(this, recipe, scratch, flat) : null;
        normal = dimension == 0 && flat == null ? new ChunkProviderGenerate(scratch, recipe.seed, false) : null;
        rules = normal == null ? null : new LandRules(scratch, normal);
        hell = dimension == -1 ? new ChunkProviderHell(scratch, recipe.seed) : null;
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
        int height = dimension == 0 ? 256 : 128;
        int high = height;
        Block[] terrain = normal != null ? blocks : new Block[256 * height];
        byte[] data = null;
        BiomeGenBase[] biomes = new BiomeGenBase[256];
        if (normal != null) {
            normal.func_147424_a(x, z, terrain);
            biomes = scratch.getWorldChunkManager().getBiomeGenAt(biomes, x << 4, z << 4, 16, 16, false);
            Arrays.fill(data = surfaces, (byte) 0);
            rules.cover(x, z, terrain, data, biomes);
            high = Math.min(256, rules.high + 2);
            // What the game adds later: snow on cold ground, and ice on cold water.
            for (int i = 0; i < 256; i++) {
                int a = i & 15, b = i >> 4, y = rules.tops[i], index = a << 12 | b << 8 | y;
                // Even on the highest mountain it is colder by less than a third.
                if (biomes[i].temperature > .48F || y == 0 || y == 255 || terrain[index] == Blocks.ice || biomes[i].getFloatTemperature((x << 4) + a, y + 1, (z << 4) + b) >= .15F) continue;
                if (terrain[index] == Blocks.water || terrain[index] == Blocks.flowing_water) terrain[index] = Blocks.ice;
                else terrain[index + 1] = Blocks.snow_layer;
                data[index] = terrain[index] == Blocks.ice ? 0 : data[index];
            }
        } else if (hell != null) {
            hell.func_147419_a(x, z, terrain);
            Arrays.fill(biomes, BiomeGenBase.hell);
        } else if (islands != null) {
            Arrays.fill(biomes, BiomeGenBase.sky);
            islands.func_147420_a(x, z, terrain, biomes);
        } else {
            Arrays.fill(biomes, LandSample.biome(flat.getBiome()));
            data = new byte[terrain.length];
            for (Object row : flat.getFlatLayers()) {
                FlatLayerInfo layer = (FlatLayerInfo) row;
                int end = Math.min(height, layer.getMinY() + layer.getLayerCount());
                for (int y = layer.getMinY(); y < end; y++) for (int i = 0; i < 256; i++) {
                    terrain[i * height + y] = layer.func_151536_b();
                    data[i * height + y] = (byte) layer.getFillBlockMeta();
                }
            }
        }
        long[] columns = new LandSample(x, z, dimension, terrain, data, biomes, high, null).columns(colors, reader);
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
