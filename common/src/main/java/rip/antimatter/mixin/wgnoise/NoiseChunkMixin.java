package rip.antimatter.mixin.wgnoise;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import rip.antimatter.worldgen.noise.NoiseStep;
import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.ScopedDensityBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Only the full chunk fill. Height and block queries retain the game's own sampler. */
@Mixin(NoiseBasedChunkGenerator.class)
abstract class NoiseChunkMixin {
    @Shadow @Final private Holder<NoiseGeneratorSettings> settings;

    @WrapOperation(method = "doFill", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/densityfunction/DensitySampler$Bound;sampleVolume(Lnet/minecraft/world/level/levelgen/densityfunction/DensityVolume;)Lnet/minecraft/world/level/levelgen/densityfunction/ScopedDensityBuffer;"))
    private ScopedDensityBuffer antimatter$density(DensitySampler.Bound sampler, DensityVolume volume,
            Operation<ScopedDensityBuffer> game, @Local(argsOnly = true) NoiseChunk chunk) {
        NoiseGeneratorSettings options = this.settings.value();
        ScopedDensityBuffer values = NoiseStep.density(chunk.randomState, options.noiseRouter().finalDensity(),
                sampler.context(), volume, chunk.aquifer(), options.aquifers().isEmpty(), sampler, new int[1]);
        return values != null ? values : game.call(sampler, volume);
    }
}
