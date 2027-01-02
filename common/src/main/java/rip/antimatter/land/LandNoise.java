package rip.antimatter.land;

import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.densityfunction.op.FindTopSurfaceFunction;
import net.minecraft.world.level.levelgen.densityfunction.op.upscale.UpscaleFunction;

/** Asks the world's own formulas for single places (Minecraft 26.4.1, whose samplers remember the parts without a height themselves). */
final class LandNoise implements LandGround {
    private final DensitySampler.Bound solid, shape;
    private final boolean rough;
    private final Solid terrain;
    private final NoiseBiomeResolver biomes;
    private final int low, high, sea;
    private final Map<Holder<Biome>, String> names = new IdentityHashMap<>();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    private final Cover cover;

    /** Only the shape and the climate, without what lies on top. */
    LandNoise(NoiseBasedChunkGenerator generator, RandomState random) {
        this(generator, random, null, null);
    }

    LandNoise(NoiseBasedChunkGenerator generator, RandomState random, LandWorld world, net.minecraft.server.level.ServerLevel level) {
        SamplerContext memory = SamplerContext.builder().enableCaches().build();
        solid = random.samplersWithContext(memory).get(generator.generatorSettings().value().noiseRouter().finalDensity());
        biomes = generator.getBiomeSource().createResolver(random.createClimateSampler(memory));
        low = generator.getMinY();
        high = low + generator.getGenDepth();
        sea = generator.getSeaLevel();
        DensityFunction f = shape(generator.generatorSettings().value().noiseRouter().chunkSurfaceLevel());
        shape = f == null ? null : random.samplersWithContext(memory).get(f);
        rough = shape != null && LandGround.agree(this, this::shape, low, high);
        int[] cell = cells(generator.generatorSettings().value().noiseRouter().finalDensity());
        terrain = new Solid(solid::sampleValue, cell[0], cell[1], low, high);
        cover = level == null ? null : LandCover.of(world, level, generator, random, biomes, memory);
    }

    @Override
    public Cover cover() {
        return cover;
    }

    @Override
    public Solid solid() {
        return terrain;
    }

    /** How wide and how tall the cells are at whose corners the game works out its terrain. */
    private static int[] cells(DensityFunction density) {
        int[] found = {4, 8, 0};
        new DfRewriteRule() {
            @Override
            public DensityFunction rewrite(DensityFunction f) {
                if (found[2] != 0) return f;
                DensityFunction g = INLINE_REFERENCE.rewrite(f);
                if (g instanceof UpscaleFunction u && u.x().cellSize() > 1 && u.y().cellSize() > 1) {
                    found[0] = u.x().cellSize();
                    found[1] = u.y().cellSize();
                    found[2] = 1;
                } else g.rewriteChildren(this);
                return f;
            }
        }.rewrite(density);
        return found;
    }

    /** The formula for the rough shape of the surface, which the game itself only uses in large steps. Null: this world has none. */
    private static DensityFunction shape(DensityFunction level) {
        DensityFunction[] found = {null};
        new DfRewriteRule() {
            @Override
            public DensityFunction rewrite(DensityFunction f) {
                if (found[0] != null) return f;
                DensityFunction g = INLINE_REFERENCE.rewrite(f);
                if (g instanceof FindTopSurfaceFunction t) found[0] = t.density();
                else g.rewriteChildren(this);
                return f;
            }
        }.rewrite(level);
        return found[0];
    }

    @Override
    public int rough(int x, int z, int near) {
        return rough ? LandSeed.surface(this::shape, x, z, low, high, near) : height(x, z, near);
    }

    /** The surface of the rough formula lies where the game would add its bumps and caves to nothing: that much is taken off in it. */
    private double shape(int x, int y, int z) {
        return shape.sampleValue(x, y, z) + 1.09375;
    }

    @Override
    public int height(int x, int z, int near) {
        return LandSeed.surface(solid::sampleValue, x, z, low, high, near);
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
