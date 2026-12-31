package ee.vance.antimatter.mixin.wgnoise;

import ee.vance.antimatter.worldgen.noise.Skipped;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** worldgen.density: a cache that was left empty is made up for when somebody asks it (see {@link Skipped}). */
@Mixin(SamplerContext.class)
abstract class SamplerContextMixin {
    @Inject(method = "sampleValueCached", at = @At("HEAD"))
    private void antimatter$point(int id, DensitySampler input, int x, int y, int z, CallbackInfoReturnable<Float> cir) {
        SamplerContext self = (SamplerContext) (Object) this;
        if (self.antimatter$skipped != null) Skipped.point(self, id);
    }

    @Inject(method = "sampleVolumeCached", at = @At("HEAD"))
    private void antimatter$volume(int id, DensitySampler input, DensityBuffer out, DensityVolume volume, CallbackInfo ci) {
        SamplerContext self = (SamplerContext) (Object) this;
        if (self.antimatter$skipped != null) Skipped.volume(self, id);
    }

    @Inject(method = "clearCaches", at = @At("HEAD"))
    private void antimatter$clear(CallbackInfo ci) {
        ((SamplerContext) (Object) this).antimatter$skipped = null;
    }
}
