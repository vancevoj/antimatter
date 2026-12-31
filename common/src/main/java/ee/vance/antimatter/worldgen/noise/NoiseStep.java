package ee.vance.antimatter.worldgen.noise;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.sim.ForeignMixins;
import java.util.Set;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.densityfunction.ScopedDensityBuffer;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;

/** Where the game's terrain step meets {@link Plan} and {@link Perlin}. */
public final class NoiseStep {
    private static final ThreadLocal<Perlin.Space> SPACE = ThreadLocal.withInitial(Perlin.Space::new);
    private static volatile Boolean alone;

    /** The plans of one world. */
    private static final class Plans {
        private volatile Entry[] entries = {};
        private final java.util.Map<DensityFunction, Levels> levels = new java.util.IdentityHashMap<>();

        private record Entry(DensityFunction function, Plan plan) { }

        static Plan of(RandomState state, DensityFunction function, DensityVolume v) {
            return of(state).of(function, v, state);
        }

        static Plans of(RandomState state) {
            Plans plans = (Plans) state.antimatter$plans;
            if (plans == null) {
                synchronized (state) {
                    plans = (Plans) state.antimatter$plans;
                    if (plans == null) state.antimatter$plans = plans = new Plans();
                }
            }
            return plans;
        }

        private Plan of(DensityFunction function, DensityVolume v, RandomState state) {
            Entry[] all = this.entries;
            if (all != null) for (Entry e : all) if (e.function == function && e.plan.covers(v)) return e.plan;
            synchronized (this) {
                for (Entry e : this.entries) if (e.function == function && e.plan.covers(v)) return e.plan;
                // the whole height of the world, in whole sections
                int from = Math.min(state.verticalAnchors().minY(), v.minBlockY()) & -16, to = Math.max(state.verticalAnchors().maxY(), v.maxBlockY()) + 16 & -16;
                Plan plan = new Plan(state, function, from, to - from);
                Log.info("Terrain noise, " + function.getDebugName() + ": " + plan.describe());
                Entry[] more = java.util.Arrays.copyOf(this.entries, this.entries.length + 1);
                more[more.length - 1] = new Entry(function, plan);
                this.entries = more;
                return plan;
            }
        }
    }

    /** Another mod that changes how the game works out noise or density functions is heard: then everything stays the game's. */
    private static boolean alone() {
        Boolean a = alone;
        if (a == null) {
            String who = null;
            String synth = "net.minecraft.world.level.levelgen.synth.", functions = "net.minecraft.world.level.levelgen.densityfunction.";
            for (String c : new String[] {synth + "GradientNoise", synth + "PerlinNoise", synth + "SmearedPerlinNoise", synth + "NoiseStack", synth + "NoiseStack$Perlin", synth + "NoiseStack$SmearedPerlin",
                synth + "BlendedNoise", functions + "generator.NoiseFunction$Sampler", functions + "op.upscale.PolymorphicUpscaler", functions + "SamplerContext", functions + "DensityFunctionCompiler",
                functions + "op.BinaryFunction", functions + "op.UnaryFunction", functions + "op.ClampFunction", functions + "op.LerpFunction", functions + "op.RangeChoiceFunction", functions + "op.IntervalSelectFunction",
                functions + "op.upscale.UpscaleFunction", "net.minecraft.world.level.levelgen.Beardifier"})
                if (who == null) who = ForeignMixins.touching(c, Set.of());
            if (who != null) Guard.disable(Feature.WORLDGEN_DENSITY, "another mod changes how terrain noise works (" + who + ")");
            alone = a = who == null;
        }
        return a;
    }

    /**
     * The final density of a chunk or column, or null for the game's own way. air receives the height from which on nothing is solid.
     */
    public static ScopedDensityBuffer density(RandomState state, DensityFunction function, SamplerContext context, DensityVolume volume, Aquifer aquifer, boolean noAquifer, DensitySampler.Bound game, int[] air) {
        if (!Feature.WORLDGEN_DENSITY.on() || !alone()) return null;
        try {
            Plan plan = Plans.of(state, function, volume);
            if (!plan.fits(volume, context)) {
                return null;
            }
            // up to where the aquifer reads the number itself; without one only the side of zero counts
            int read = noAquifer ? Integer.MIN_VALUE : aquifer instanceof Aquifer.NoiseBasedAquifer a ? a.skipSamplingAboveY : Integer.MAX_VALUE;
            ScopedDensityBuffer buffer = context.acquireBuffer(volume);
            boolean done = false;
            try {
                air[0] = plan.fill(context, volume, buffer, read, false);
                done = true;
            } finally {
                if (!done) buffer.close();
            }
            Skipped.note(context, plan, game.sampler(), volume);
            return buffer;
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_DENSITY, t);
            return null;
        }
    }

    /** The numbers of any function for the chunk that is being built (ore veins), or null for the game's own way. */
    public static DensityBuffer values(RandomState state, DensityFunction function, DensitySampler.Bound game, DensityVolume volume) {
        if (!Feature.WORLDGEN_DENSITY.on() || !alone()) return null;
        try {
            Plan plan = Plans.of(state, function, volume);
            if (!plan.fits(volume, game.context())) return null;
            DensityBuffer buffer = DensityBuffer.createUnpooled(volume.size());
            plan.fill(game.context(), volume, buffer);
            Skipped.note(game.context(), plan, game.sampler(), volume);
            return buffer;
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_DENSITY, t);
            return null;
        }
    }

    /** Once per game tick and world, where the game cleans up its own buffers. */
    public static void tick(RandomState state) {
        Plans plans = (Plans) state.antimatter$plans;
        if (plans != null && plans.entries != null) for (Plans.Entry e : plans.entries) e.plan.tick();
    }

    /** The world's memory for the height of the land around water, or null when the function is not only the game's own arithmetic. */
    public static Object levels(RandomState state, DensityFunction function, SamplerContext context) {
        if (!Feature.WORLDGEN_DENSITY.on() || !alone() || !Levels.pure(context)) return null;
        try {
            Plans plans = Plans.of(state);
            synchronized (plans.levels) {
                if (!plans.levels.containsKey(function)) plans.levels.put(function, Plan.pure(function) ? new Levels() : null);
                return plans.levels.get(function);
            }
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_DENSITY, t);
            return null;
        }
    }

    /** NoiseFunction with shifted places on a level square. False: the game's own loop. */
    public static boolean shifted(Perlin.Layer[] layers, SamplerContext context, DensityBuffer out, DensityVolume v, DensitySampler shiftX, DensitySampler shiftZ, double xzScale, double yScale) {
        try (ScopedDensityBuffer z = context.acquireBuffer(v)) {
            shiftX.sampleVolume(context, out, v);
            shiftZ.sampleVolume(context, z, v);
            if (Shifted.fill(layers, out, z, v, xzScale, yScale, PLACES.get())) return true;
        }
        return false;
    }

    /** The layers of a noise at their own frequency; empty when it is not the game's. */
    public static Perlin.Layer[] layers(net.minecraft.world.level.levelgen.synth.Noise noise) {
        Perlin.Layer[] l = Perlin.layers(noise, 1.0, 1.0, 1.0F);
        return l == null ? new Perlin.Layer[0] : l;
    }

    public static boolean on() {
        return Feature.WORLDGEN_DENSITY.on() && alone();
    }

    private static final ThreadLocal<double[][]> PLACES = ThreadLocal.withInitial(() -> new double[2][]);

    /** PerlinNoise.addToVolume and the smeared one. False: the game's own loop. */
    public static boolean add(PerlinNoise noise, DensityBuffer buffer, DensityVolume v, double xzScale, double yScale, float amplitude) {
        if (!Feature.WORLDGEN_DENSITY.on() || !alone()) return false;
        Perlin.add(new Perlin.Layer(noise, xzScale, yScale, amplitude), SPACE.get(), buffer.asArrayUnsafe(), 0, v.sizeY(), v.sizeX(), v.sizeZ(),
            v.minBlockX(), v.minBlockZ(), v.stepBlockX(), v.stepBlockZ(), v.minBlockY(), v.stepBlockY(), 0, v.sizeY());
        return true;
    }

    private NoiseStep() {}
}
