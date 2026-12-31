package ee.vance.antimatter.mixin.wglean;

import ee.vance.antimatter.worldgen.AllocFreeRandom;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.OreVeinifier;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * worldgen.lean: ore veins draw their up to three floats per block from a reusable per thread source seeded as
 * vanilla's {@code at(x, y, z)} seeds a new one (AllocFreeRandom). The draws of one block finish before the filler
 * runs again on that thread (the density functions computed between them never fill blocks).
 */
@Mixin(OreVeinifier.class)
public abstract class OreVeinRandomMixin {
    @Redirect(method = "lambda$create$0", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/PositionalRandomFactory;at(III)Lnet/minecraft/util/RandomSource;"))
    private static RandomSource antimatter$at(PositionalRandomFactory factory, int x, int y, int z) {
        if (AllocFreeRandom.fast(factory)) {
            return AllocFreeRandom.seed(AllocFreeRandom.ore(), factory, x, y, z);
        }
        return factory.at(x, y, z);
    }
}
