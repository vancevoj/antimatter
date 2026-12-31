package ee.vance.antimatter.mixin.wgnoise;

import ee.vance.antimatter.worldgen.noise.NoiseStep;
import net.minecraft.world.level.levelgen.RandomState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** worldgen.density: working space of plans is given back when no land is made for a while. */
@Mixin(RandomState.class)
abstract class RandomStateMixin {
    @Inject(method = "garbageCollect", at = @At("TAIL"))
    private void antimatter$tick(CallbackInfo ci) {
        NoiseStep.tick((RandomState) (Object) this);
    }
}
