package rip.antimatter.land;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Asks a world generator for heights the way structures do, column by column. Slower than the formulas, but every
 * generator knows the answer: flat worlds, and those of mods that build their land in ways of their own.
 */
final class LandAsk implements LandGround {
    private final ChunkGenerator generator;
    private final LevelHeightAccessor level;
    private final RandomState random;
    private final BiomeResolver biomes;
    private final Map<Holder<Biome>, String> names = new IdentityHashMap<>();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final boolean flat;
    private final int sea, ground;

    LandAsk(ChunkGenerator generator, LevelHeightAccessor level, RandomState random) {
        this.generator = generator;
        this.level = level;
        this.random = random;
        biomes = generator.getBiomeSource().createResolver(random.createClimateSampler(SamplerContext.builder().enableCaches().build()));
        flat = generator.getClass() == FlatLevelSource.class;
        // Where the world begins, not where the generator says it does: a flat one names 0 in every world.
        int low = level.getMinY(), water = flat ? low : generator.getSeaLevel(), top = NONE;
        if (flat) {
            List<BlockState> layers = ((FlatLevelSource) generator).settings().getLayers();
            for (int i = Math.min(layers.size(), level.getHeight()) - 1; i >= 0 && top == NONE; i--) {
                BlockState s = layers.get(i);
                if (s == null || s.isAir()) continue;
                if (!s.is(Blocks.WATER)) top = low + i + 1;
                else if (water == low) water = low + i + 1;
            }
        }
        ground = top;
        sea = water;
    }

    @Override
    public int height(int x, int z, int near) {
        if (flat) return ground;
        NoiseColumn column = generator.getBaseColumn(x, z, level, random);
        for (int y = level.getMaxY(); y >= level.getMinY(); y--) {
            BlockState s = column.getBlock(y);
            if (s != null && !s.isAir() && s.getFluidState().isEmpty()) return y + 1;
        }
        return NONE;
    }

    @Override
    public Climate climate(int x, int y, int z) {
        Holder<Biome> holder = biomes.getNoiseBiome(x >> 2, y >> 2, z >> 2);
        Biome b = holder.value();
        String name = names.computeIfAbsent(holder, LandWorld::name);
        boolean cold = b.hasPrecipitation() && b.coldEnoughToSnow(pos.set(x, y, z), sea);
        return new Climate(name, LandPaint.guess(name, b.getBaseTemperature(), b.getGrassColor(x, z)), b.getWaterColor(), cold, cold);
    }

    @Override
    public int sea() {
        return sea;
    }
}
