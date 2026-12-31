package ee.vance.antimatter.worldgen;

import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.wglean.XoroFactoryAccess;
import ee.vance.antimatter.sim.ForeignMixins;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;

import java.util.Set;

/**
 * worldgen.lean: the per block positional randoms of new terrain without new objects. The surface rules' vertical
 * gradient and the ore veins ask their positional factory for a new random source at every block they test (three
 * objects each); with vanilla's Xoroshiro factory they get a reusable {@link PosRandom} seeded the same way instead,
 * so they draw the same floats. Any other factory (the legacy one of old-style noise settings, or a subclass) is asked
 * as before. Steps aside when another mod's mixin changes these methods.
 */
public final class AllocFreeRandom {
    private static final ThreadLocal<PosRandom> ORE = ThreadLocal.withInitial(PosRandom::new);
    private static volatile int state;

    private AllocFreeRandom() {
    }

    /** The reusable source may stand in for {@code factory.at(...)}. */
    public static boolean fast(PositionalRandomFactory factory) {
        if (factory.getClass() != XoroshiroRandomSource.XoroshiroPositionalRandomFactory.class || !WorldgenLean.on()) {
            return false;
        }
        int s = state;
        if (s == 0) {
            s = check();
        }
        return s > 0;
    }

    /** {@code r} in the state of the source {@code factory.at(x, y, z)} returns (factory checked by {@link #fast}). */
    public static PosRandom seed(PosRandom r, PositionalRandomFactory factory, int x, int y, int z) {
        XoroFactoryAccess a = (XoroFactoryAccess) factory;
        return r.at(a.antimatter$seedLo(), a.antimatter$seedHi(), x, y, z);
    }

    /** This thread's source for the ore vein filler. */
    public static PosRandom ore() {
        return ORE.get();
    }

    private static synchronized int check() {
        if (state != 0) {
            return state;
        }
        int s = 1;
        try {
            String who = ForeignMixins.touching("net.minecraft.world.level.levelgen.OreVeinifier", Set.of("create", "lambda$create$0"));
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.world.level.levelgen.SurfaceRules$VerticalGradientConditionSource$1VerticalGradientCondition", Set.of("compute"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.world.level.levelgen.XoroshiroRandomSource$XoroshiroPositionalRandomFactory", Set.of("at"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.world.level.levelgen.XoroshiroRandomSource", Set.of());
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.world.level.levelgen.Xoroshiro128PlusPlus", Set.of());
            }
            if (who != null) {
                Log.info("worldgen.lean: positional randoms of ore veins and surface gradients left to vanilla, another mod changes them (" + who + ")");
                s = -1;
            } else {
                Log.info("worldgen.lean: ore veins and surface gradients draw from reused positional randoms");
            }
        } catch (Throwable t) {
            Log.warn("worldgen.lean: positional random check failed (" + t + "); vanilla's new sources stay");
            s = -1;
        }
        state = s;
        return s;
    }
}
