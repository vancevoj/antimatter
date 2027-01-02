package rip.antimatter.land;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Asks the world's own formulas for single places (Minecraft 1.21.1). The formulas mark the parts that do not depend on the
 * height. While one column is searched those parts are asked for again and again with the same result, so here every
 * marked part remembers its last answer. That is why each worker has its own copy.
 */
final class LandNoise implements LandGround {
    /** Where the place is that the formulas are asked for. */
    private static final class Here implements DensityFunction.FunctionContext {
        int x, y, z;

        @Override
        public int blockX() {
            return x;
        }

        @Override
        public int blockY() {
            return y;
        }

        @Override
        public int blockZ() {
            return z;
        }
    }

    /** A part of the formulas that is the same for a whole column, or for four by four of them. */
    private static final class Column implements DensityFunction {
        private final DensityFunction of;
        private final int shift;
        private final Here at = new Here();
        private boolean any;
        private double last;

        Column(DensityFunction of, int shift) {
            this.of = of;
            this.shift = shift;
        }

        @Override
        public double compute(FunctionContext c) {
            int x = c.blockX() >> shift << shift, z = c.blockZ() >> shift << shift;
            if (any && at.x == x && at.z == z) return last;
            at.x = x;
            at.z = z;
            any = true;
            return last = of.compute(at);
        }

        @Override
        public void fillArray(double[] to, ContextProvider places) {
            places.fillAllDirectly(to, this);
        }

        @Override
        public DensityFunction mapAll(Visitor v) {
            return v.apply(this);
        }

        @Override
        public double minValue() {
            return of.minValue();
        }

        @Override
        public double maxValue() {
            return of.maxValue();
        }

        @Override
        public KeyDispatchDataCodec<? extends DensityFunction> codec() {
            return of.codec();
        }
    }

    private final Here here = new Here();
    private final DensityFunction solid, shape;
    private final boolean rough;
    private final Solid terrain;
    private final BiomeSource biomes;
    private final net.minecraft.world.level.biome.Climate.Sampler climate;
    private final int low, high, sea;
    private final Map<Holder<Biome>, String> names = new IdentityHashMap<>();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    private final Cover cover;

    /** Only the shape and the climate, without what lies on top. */
    LandNoise(NoiseBasedChunkGenerator generator, RandomState random) {
        this(generator, random, null, null);
    }

    LandNoise(NoiseBasedChunkGenerator generator, RandomState random, LandWorld world, net.minecraft.server.level.ServerLevel level) {
        Map<DensityFunction, DensityFunction> made = new HashMap<>();
        NoiseRouter r = random.router().mapAll(f -> made.computeIfAbsent(f, LandNoise::remembering));
        solid = r.finalDensity();
        shape = within(r.preliminarySurfaceLevel());
        biomes = generator.getBiomeSource();
        // Only the game's list of climates asks for nothing but the six numbers. Others may look for more in the world's own sampler: Fabric API keeps the seed for the End there.
        climate = biomes instanceof MultiNoiseBiomeSource ? new net.minecraft.world.level.biome.Climate.Sampler(r.temperature(), r.vegetation(), r.continents(), r.erosion(), r.depth(), r.ridges(), List.of()) : random.sampler();
        low = generator.getMinY();
        high = low + generator.getGenDepth();
        sea = generator.getSeaLevel();
        rough = shape != null && LandGround.agree(this, this::shape, low, high);
        var cells = generator.generatorSettings().value().noiseSettings();
        terrain = new Solid(this::at, cells.getCellWidth(), cells.getCellHeight(), low, high);
        cover = level == null ? null : LandCover.of(world, level, generator, random, (x, y, z) -> biomes.getNoiseBiome(x, y, z, climate));
    }

    @Override
    public Solid solid() {
        return terrain;
    }

    @Override
    public Cover cover() {
        return cover;
    }

    /** The formula for the rough shape of the surface, which the game itself only uses in large steps. Null: this world has none. */
    private static DensityFunction within(DensityFunction level) {
        DensityFunction[] found = {null};
        level.mapAll(f -> {
            if (found[0] == null && f instanceof DensityFunctions.FindTopSurface t) found[0] = t.density();
            return f;
        });
        return found[0];
    }

    private static DensityFunction remembering(DensityFunction f) {
        // A name for a part of the formulas only hands the question on, and that a hundred times for every place.
        if (f instanceof DensityFunctions.HolderHolder h) return h.function().value();
        if (!(f instanceof DensityFunctions.MarkerOrMarked m)) return f;
        Object type = m.type(); // the names of the kinds are not public, their texts are
        return switch (String.valueOf(type)) {
            case "FlatCache" -> new Column(m.wrapped(), 2);
            case "Cache2D" -> new Column(m.wrapped(), 0);
            default -> m.wrapped();
        };
    }

    @Override
    public int height(int x, int z, int near) {
        return LandSeed.surface(this::at, x, z, low, high, near);
    }

    @Override
    public int rough(int x, int z, int near) {
        return rough ? LandSeed.surface(this::shape, x, z, low, high, near) : height(x, z, near);
    }

    /** The surface of the rough formula lies where the game would add its bumps and caves to nothing: that much is taken off in it. */
    private double shape(int x, int y, int z) {
        here.x = x;
        here.y = y;
        here.z = z;
        return shape.compute(here) + 1.09375;
    }

    private double at(int x, int y, int z) {
        here.x = x;
        here.y = y;
        here.z = z;
        return solid.compute(here);
    }

    @Override
    public Climate climate(int x, int y, int z) {
        Holder<Biome> holder = biomes.getNoiseBiome(x >> 2, y >> 2, z >> 2, climate);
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
