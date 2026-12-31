package ee.vance.antimatter.mixin.wgnoise;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.worldgen.AquiferFast;
import ee.vance.antimatter.worldgen.noise.NoiseStep;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensitySamplerSet;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.densityfunction.ScopedDensityBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** worldgen.density: the final density of a new chunk comes from {@link ee.vance.antimatter.worldgen.noise.Plan}. */
@Mixin(NoiseChunk.class)
abstract class NoiseChunkMixin {
    @Shadow @Final private Aquifer aquifer;
    @Shadow @Final private SamplerContext samplerContext;

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/Aquifer$Config;create(Lnet/minecraft/world/level/levelgen/densityfunction/DensitySamplerSet;Lnet/minecraft/world/level/levelgen/PositionalRandomFactory;Lnet/minecraft/world/level/levelgen/densityfunction/DensityVolume;Lnet/minecraft/world/level/levelgen/Aquifer$FluidPicker;)Lnet/minecraft/world/level/levelgen/Aquifer;"))
    private Aquifer antimatter$aquifer(Aquifer.Config config, DensitySamplerSet samplers, PositionalRandomFactory random, DensityVolume volume, Aquifer.FluidPicker fluid, Operation<Aquifer> game, @Local(argsOnly = true) RandomState state) {
        Aquifer made = game.call(config, samplers, random, volume, fluid);
        if (made instanceof Aquifer.NoiseBasedAquifer a) a.antimatter$levels = NoiseStep.levels(state, config.surfaceLevel(), this.samplerContext);
        return made;
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/densityfunction/DensitySampler$Bound;sampleVolume(Lnet/minecraft/world/level/levelgen/densityfunction/DensityVolume;)Lnet/minecraft/world/level/levelgen/densityfunction/ScopedDensityBuffer;"))
    private ScopedDensityBuffer antimatter$density(DensitySampler.Bound sampler, DensityVolume volume, Operation<ScopedDensityBuffer> game,
                                                   @Local(argsOnly = true) RandomState state, @Local(argsOnly = true) DensityFunction function, @Local(argsOnly = true) Aquifer.Config config) {
        int[] air = {Integer.MAX_VALUE};
        ScopedDensityBuffer buffer = NoiseStep.density(state, function, this.samplerContext, volume, this.aquifer, config == null, sampler, air);
        if (buffer == null) return game.call(sampler, volume);
        ((NoiseChunk) (Object) this).antimatter$airAbove = air[0];
        if (this.aquifer instanceof AquiferFast.Fast fast) fast.antimatter$airFrom(air[0]);   // its search for the top of a column starts there
        return buffer;
    }
}
