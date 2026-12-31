package ee.vance.antimatter.mixin.wgnoise;

import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.worldgen.noise.NoiseStep;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.MaterialRules;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** worldgen.density: where ore veins run is worked out like the density of the land: noise only where it can matter. */
@Mixin(MaterialRuleContext.class)
abstract class RuleDensityMixin {
    @Shadow @Final private RandomState randomState;

    @Inject(method = "getDensitiesInChunk", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/material/MaterialRuleContext$PrefillableDensityGetter;prefillIfNeeded()V"))
    private void antimatter$fill(DensityFunction function, boolean prefill, CallbackInfoReturnable<MaterialRules.DensityGetter> cir, @Local MaterialRuleContext.PrefillableDensityGetter getter) {
        if (getter.prefillBuffer == null && !getter.is2d) getter.prefillBuffer = NoiseStep.values(this.randomState, function, getter.sampler, getter.prefillVolume);
    }
}
