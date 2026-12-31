package ee.vance.antimatter.worldgen;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.sim.ForeignMixins;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Arrays;
import java.util.Set;
import java.util.function.Supplier;

/**
 * worldgen.lean: the per block calls of new terrain without per block objects (mixins wglean.*). On a 4 thread computer
 * flying into new terrain, world generation allocated about 100 MB/s, a third of it in three places, every block:
 * the material rule list and the surface rule sequences walked their lists with a fresh iterator (31 MB/s), and the
 * surface context made a new memoizing biome supplier around a new lambda for every block height (13 MB/s). Here the
 * lists are walked by index (they are immutable lists: same elements, same order, same early exit) and each surface
 * context keeps one resettable lazy biome (same lookup, same mutable position written, at the same first use). The
 * density sum of two arrays (DensityFunctions.Ap2 ADD, 5.5 MB/s) fills its second operand into a per thread scratch
 * array, cleared to zero first as vanilla's new array is, instead of a new array per call.
 * Steps aside when another mod's mixin touches these methods.
 */
public final class WorldgenLean {
    private static volatile int state;

    private WorldgenLean() {
    }

    /** The fast paths may run (feature on, no foreign mixin on the methods they replace). */
    public static boolean on() {
        int s = state;
        if (s == 0) {
            s = check();
        }
        return s > 0 && Feature.WORLDGEN_LEAN.on();
    }

    /** The map is chunk-local. Foreign edits of its lookup keep their original method and call order. */
    public static boolean reuseMapper() {
        return Feature.WORLDGEN_LEAN.on() && MapperCheck.CLEAR;
    }

    private static final class MapperCheck {
        static final boolean CLEAR = unchanged();

        private static boolean unchanged() {
            try {
                boolean clear = ForeignPatches.touching("net.minecraft.world.level.levelgen.NoiseChunk", "wrap") == null;
                Log.info(clear ? "worldgen.lean: one mapper per noise chunk" : "worldgen.lean: keeping patched noise mapping");
                return clear;
            } catch (Throwable t) {
                Guard.fail(Feature.WORLDGEN_LEAN, t);
                return false;
            }
        }
    }

    private static synchronized int check() {
        if (state != 0) {
            return state;
        }
        int s = 1;
        try {
            String who = ForeignMixins.touching("net.minecraft.world.level.levelgen.material.MaterialRuleList", Set.of("calculate"));
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.world.level.levelgen.SurfaceRules$SequenceRule", Set.of("tryApply"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.world.level.levelgen.SurfaceRules$Context", Set.of("updateY"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.world.level.levelgen.DensityFunctions$Ap2", Set.of("fillArray"));
            }
            if (who != null) {
                Guard.disable(Feature.WORLDGEN_LEAN, "another mod changes the rule walks (" + who + ")");
                s = -1;
            } else {
                Log.info("worldgen.lean: rule lists walked by index, one lazy biome per surface context");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_LEAN, t);
            s = -1;
        }
        state = s;
        return s;
    }

    /** Ap2's operation: 0 add, 1 multiply, 2 min, 3 max (vanilla's enum is package private: read once by name). */
    private static final MethodHandle AP2_TYPE;

    static {
        MethodHandle h = null;
        try {
            Class<?> ap2 = Class.forName("net.minecraft.world.level.levelgen.DensityFunctions$Ap2", false, WorldgenLean.class.getClassLoader());
            MethodHandles.Lookup l = MethodHandles.privateLookupIn(ap2, MethodHandles.lookup());
            Class<?> type = ap2.getMethod("type").getReturnType();
            h = l.findVirtual(ap2, "type", MethodType.methodType(type)).asType(MethodType.methodType(Object.class, Object.class));
        } catch (Throwable t) {
            Log.warn("worldgen.lean: density sum type not readable (" + t + "); sums keep vanilla's arrays");
        }
        AP2_TYPE = h;
    }

    /**
     * The operation of an Ap2 density function (0 add, 1 multiply, 2 min, 3 max), or 4 when it cannot be read (the
     * caller then fills the array point by point through the function's own compute: the same values).
     */
    public static int ap2Kind(Object ap2) {
        if (AP2_TYPE == null) {
            return 4;
        }
        try {
            String n = ((Enum<?>) AP2_TYPE.invokeExact(ap2)).name();
            return switch (n) {
                case "ADD" -> 0;
                case "MUL" -> 1;
                case "MIN" -> 2;
                case "MAX" -> 3;
                default -> 4;
            };
        } catch (Throwable t) {
            return 4;
        }
    }

    /** Per thread scratch arrays for density sums, one per nesting depth (an operand may itself be a sum). */
    private static final class Sums {
        double[][] arrays = new double[8][];
        int depth;
    }

    private static final ThreadLocal<Sums> SUMS = ThreadLocal.withInitial(Sums::new);

    /** A zeroed array of exactly {@code length} for the second operand of a sum; null when the fast path is off. */
    public static double[] borrow(int length) {
        if (AP2_TYPE == null || !on()) {
            return null;
        }
        Sums s = SUMS.get();
        int d = s.depth;
        if (d == s.arrays.length) {
            s.arrays = Arrays.copyOf(s.arrays, d * 2);
        }
        double[] a = s.arrays[d];
        if (a == null || a.length != length) {
            a = s.arrays[d] = new double[length];
        } else {
            Arrays.fill(a, 0.0);
        }
        s.depth = d + 1;
        return a;
    }

    /** Gives back the array {@link #borrow} gave (call in a finally block). */
    public static void giveBack() {
        SUMS.get().depth--;
    }

    public static String line() {
        String st = Feature.WORLDGEN_LEAN.on() ? (state < 0 ? "stepped aside" : "on") : (Guard.blocked(Feature.WORLDGEN_LEAN) ? "stepped aside" : "off");
        return "worldgen lean (no per block objects in rule walks): " + st;
    }

    /** The surface context's biome at a position, looked up as vanilla's lambda does (SurfaceContextLeanMixin). */
    public interface BiomeAt {
        Holder<Biome> antimatter$biomeAt(int x, int y, int z);
    }

    /**
     * Vanilla's {@code Suppliers.memoize(() -> biomeGetter.apply(pos.set(x, y, z)))}, one per surface context, reset
     * for each block height: the lookup runs at the first {@code get()} and is kept until the next reset.
     */
    public static final class LazyBiome implements Supplier<Holder<Biome>> {
        private final BiomeAt context;
        private int x;
        private int y;
        private int z;
        private boolean known;
        private Holder<Biome> value;

        public LazyBiome(BiomeAt context) {
            this.context = context;
        }

        public LazyBiome reset(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.known = false;
            this.value = null;
            return this;
        }

        @Override
        public Holder<Biome> get() {
            if (!known) {
                value = context.antimatter$biomeAt(x, y, z);
                known = true;
            }
            return value;
        }
    }
}
