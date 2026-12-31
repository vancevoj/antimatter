package ee.vance.antimatter.mixin.wgbiomes;

import ee.vance.antimatter.worldgen.BiomeColumns;
import ee.vance.antimatter.worldgen.ClimateTree;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** One biome search per column above the ground: {@link BiomeColumns}. */
@Mixin(MultiNoiseBiomeSource.class)
public abstract class BiomeSourceMixin {
    @Shadow
    private Climate.ParameterList<Holder<Biome>> parameters() {
        throw new AssertionError();
    }

    @Inject(method = "createResolverForChunk", at = @At("HEAD"), cancellable = true)
    private void antimatter$columns(Climate.Sampler sampler, int minQuartX, int minQuartY, int minQuartZ, int quartSizeX, int quartSizeY, int quartSizeZ, CallbackInfoReturnable<NoiseBiomeResolver> cir) {
        if (!BiomeColumns.active()) {
            return;
        }
        Climate.RTree<Holder<Biome>> tree = this.parameters().index;
        ClimateTree flat = BiomeColumns.flat(tree);
        if (flat == null) {
            return;
        }
        DensityVolume volume = new DensityVolume(quartSizeX, quartSizeY, quartSizeZ, QuartPos.toBlock(minQuartX), QuartPos.toBlock(minQuartY), QuartPos.toBlock(minQuartZ), 4, 4, 4);
        int size = volume.size();
        DensityBuffer temperature = DensityBuffer.createUnpooled(size), vegetation = DensityBuffer.createUnpooled(size), continents = DensityBuffer.createUnpooled(size);
        DensityBuffer erosion = DensityBuffer.createUnpooled(size), depth = DensityBuffer.createUnpooled(size), ridges = DensityBuffer.createUnpooled(size);
        sampler.temperature().sampleVolume(temperature, volume);
        sampler.humidity().sampleVolume(vegetation, volume);
        sampler.continentalness().sampleVolume(continents, volume);
        sampler.erosion().sampleVolume(erosion, volume);
        sampler.depth().sampleVolume(depth, volume);
        sampler.weirdness().sampleVolume(ridges, volume);
        cir.setReturnValue(new BiomeColumns(tree, flat, volume, minQuartX, minQuartY, minQuartZ, temperature, vegetation, continents, erosion, depth, ridges));
    }
}
