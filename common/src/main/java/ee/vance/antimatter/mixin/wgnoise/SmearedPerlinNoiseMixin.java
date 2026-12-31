package ee.vance.antimatter.mixin.wgnoise;

import ee.vance.antimatter.worldgen.noise.NoiseStep;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import net.minecraft.world.level.levelgen.synth.SmearedPerlinNoise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** worldgen.density: whole volumes of noise go through {@link ee.vance.antimatter.worldgen.noise.Perlin}. */
@Mixin(SmearedPerlinNoise.class)
abstract class SmearedPerlinNoiseMixin {
    @Inject(method = "addToVolume", at = @At("HEAD"), cancellable = true)
    private void antimatter$add(DensityBuffer buffer, DensityVolume volume, double xzScale, double yScale, float amplitude, CallbackInfo ci) {
        if (NoiseStep.add((PerlinNoise) (Object) this, buffer, volume, xzScale, yScale, amplitude)) ci.cancel();
    }
}
