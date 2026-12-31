package ee.vance.antimatter.worldgen;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.probe.Watch;
import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions.HolderHolder;
import net.minecraft.world.level.levelgen.DensityFunctions.Spline.Coordinate;
import net.minecraft.world.level.levelgen.NoiseChunk;

import java.util.Arrays;
import java.util.concurrent.atomic.LongAdder;

/** Bounded scratch for the one stock NoiseRouter.mapAll call in the NoiseChunk constructor. */
public final class DensityPass {
    private static final ThreadLocal<DensityPass> LOCAL = ThreadLocal.withInitial(DensityPass::new);
    private static final int SLOTS = 32;
    private static final LongAdder visits = new LongAdder();
    private static final LongAdder saved = new LongAdder();
    private static final LongAdder splines = new LongAdder();

    private final HolderHolder[] holders = new HolderHolder[SLOTS];
    private final Coordinate[] coordinates = new Coordinate[SLOTS];
    private DensityFunction.Visitor owner;
    private boolean profiling;
    private int calls, hits, trees;

    private DensityPass() {}

    private static final class Compatibility {
        static final boolean CLEAR = unchanged();

        private static boolean unchanged() {
            String chunk = "net.minecraft.world.level.levelgen.NoiseChunk";
            String density = "net.minecraft.world.level.levelgen.DensityFunctions$";
            boolean clear = ForeignPatches.touching(chunk, "<init>") == null
                    && ForeignPatches.touching(chunk, "wrap") == null
                    && ForeignPatches.touching(chunk, "wrapNew") == null
                    && ForeignPatches.touching("net.minecraft.world.level.levelgen.NoiseRouter", "mapAll") == null
                    && ForeignPatches.on(density + "HolderHolder", density + "Spline", density + "Spline$Coordinate",
                        "net.minecraft.core.Holder$Direct", "net.minecraft.util.CubicSpline$Multipoint") == null;
            Log.info(clear ? "worldgen.densityReuse: stock terrain mapping"
                    : "worldgen.densityReuse: leaving patched terrain mapping alone");
            return clear;
        }
    }

    public static DensityPass begin(DensityFunction.Visitor visitor) {
        if (!Feature.WORLDGEN_DENSITY_REUSE.on() || visitor == null) return null;
        try {
            Class<?> type = visitor.getClass();
            if (!type.isHidden() || !type.isSynthetic() || type.getNestHost() != NoiseChunk.class
                    || !Compatibility.CLEAR) return null;
            DensityPass pass = LOCAL.get();
            // Nested construction uses its own visitor, which falls through to vanilla.
            if (pass.owner != null) return null;
            pass.profiling = Watch.on();
            pass.owner = visitor;
            return pass;
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_DENSITY_REUSE, t);
            return null;
        }
    }

    public static DensityPass active(DensityFunction.Visitor visitor) {
        if (visitor == null || !Feature.WORLDGEN_DENSITY_REUSE.on()) return null;
        try {
            DensityPass pass = LOCAL.get();
            return pass.owner == visitor ? pass : null;
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_DENSITY_REUSE, t);
            return null;
        }
    }

    /** Always run the original child mapping before looking up its result. A hit only skips two wrapper objects. */
    public DensityFunction holder(HolderHolder source, DensityFunction child) {
        DensityFunction mapped = child.mapAll(owner);
        HolderHolder wrapper;
        try {
            if (profiling) calls++;
            if (mapped == child) {
                wrapper = source;
                if (profiling) hits++;
            } else {
                int i = System.identityHashCode(mapped) & (SLOTS - 1);
                wrapper = holders[i];
                if (wrapper == null || wrapper.function().value() != mapped) {
                    wrapper = holders[i] = new HolderHolder(new Holder.Direct<>(mapped));
                } else if (profiling) {
                    hits++;
                }
            }
        } catch (Throwable t) {
            // Child callbacks can register caches. Only rebuild the wrapper on a local failure.
            Guard.fail(Feature.WORLDGEN_DENSITY_REUSE, t);
            wrapper = new HolderHolder(new Holder.Direct<>(mapped));
        }
        return owner.apply(wrapper);
    }

    public Coordinate coordinate(Coordinate source, DensityFunction child) {
        DensityFunction mapped = child.mapAll(owner);
        try {
            if (profiling) calls++;
            if (mapped == child) {
                if (profiling) hits++;
                return source;
            }
            int i = System.identityHashCode(mapped) & (SLOTS - 1);
            Coordinate wrapper = coordinates[i];
            if (wrapper == null || wrapper.function().value() != mapped) {
                return coordinates[i] = new Coordinate(new Holder.Direct<>(mapped));
            }
            if (profiling) hits++;
            return wrapper;
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_DENSITY_REUSE, t);
            return new Coordinate(new Holder.Direct<>(mapped));
        }
    }

    public void visitingTree() {
        if (profiling) trees++;
    }

    public void end() {
        owner = null;
        Arrays.fill(holders, null);
        Arrays.fill(coordinates, null);
        if (profiling) {
            try {
                visits.add(calls);
                saved.add(hits);
                splines.add(trees);
            } catch (Throwable t) {
                Guard.fail(Feature.WORLDGEN_DENSITY_REUSE, t);
            }
            calls = hits = trees = 0;
        }
    }

    public static String line() {
        return "Terrain mapping while watched: reused " + saved.sum() + "/" + visits.sum()
                + " wrapper pairs across " + splines.sum() + " spline visits";
    }
}
