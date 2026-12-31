package ee.vance.antimatter.mixin.wglean;

import ee.vance.antimatter.worldgen.AllocFreeRandom;
import ee.vance.antimatter.worldgen.PosRandom;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * worldgen.lean: the surface rules' vertical gradient (bedrock floor, deepslate transition) draws its one float per
 * block from a reusable source seeded as vanilla's {@code at(x, y, z)} seeds a new one (AllocFreeRandom). The condition
 * belongs to one surface context, so one chunk on one thread; the float is drawn before the next call.
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.SurfaceRules$VerticalGradientConditionSource$1VerticalGradientCondition")
public abstract class VerticalGradientRandomMixin {
    @Unique private PosRandom antimatter$random;

    @Redirect(method = "compute", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/PositionalRandomFactory;at(III)Lnet/minecraft/util/RandomSource;"))
    private RandomSource antimatter$at(PositionalRandomFactory factory, int x, int y, int z) {
        if (AllocFreeRandom.fast(factory)) {
            PosRandom r = this.antimatter$random;
            if (r == null) {
                r = this.antimatter$random = new PosRandom();
            }
            return AllocFreeRandom.seed(r, factory, x, y, z);
        }
        return factory.at(x, y, z);
    }
}
