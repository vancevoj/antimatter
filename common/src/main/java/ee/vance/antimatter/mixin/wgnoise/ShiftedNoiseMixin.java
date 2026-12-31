package ee.vance.antimatter.mixin.wgnoise;

import ee.vance.antimatter.worldgen.noise.NoiseStep;
import ee.vance.antimatter.worldgen.noise.Perlin;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.densityfunction.generator.NoiseFunction;
import net.minecraft.world.level.levelgen.synth.Noise;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** worldgen.density: climate and the shape of the land, all points of a chunk at once (see NoiseStep.shifted). */
@Mixin(NoiseFunction.ShiftedXzSampler.class)
abstract class ShiftedNoiseMixin {
    @Shadow @Final private DensitySampler shiftX;
    @Shadow @Final private DensitySampler shiftZ;
    @Shadow @Final private Noise noise;
    @Shadow @Final private double xzScale;
    @Shadow @Final private double yScale;
    @Unique private Perlin.Layer[] antimatter$layers;

    @Inject(method = "sampleVolume", at = @At("HEAD"), cancellable = true)
    private void antimatter$square(SamplerContext context, DensityBuffer out, DensityVolume volume, CallbackInfo ci) {
        if (volume.sizeY() != 1 || volume.size() < 4 || !NoiseStep.on()) return;
        Perlin.Layer[] layers = this.antimatter$layers;
        if (layers == null) this.antimatter$layers = layers = NoiseStep.layers(this.noise);
        if (layers.length > 0 && NoiseStep.shifted(layers, context, out, volume, this.shiftX, this.shiftZ, this.xzScale, this.yScale)) ci.cancel();
    }
}
