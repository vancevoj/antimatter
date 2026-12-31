package ee.vance.antimatter.mixin.wgbiomes;

import ee.vance.antimatter.worldgen.BiomeBorders;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.CachedChunkBiomeResolver;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Border offsets only where two biomes meet: {@link BiomeBorders}. */
@Mixin(CachedChunkBiomeResolver.class)
public abstract class ChunkBiomesMixin {
    @Shadow @Final private int ySize;
    @Shadow @Final private int minQuartX;
    @Shadow @Final private int minQuartY;
    @Shadow @Final private int minQuartZ;
    @Unique private BiomeBorders antimatter$borders;

    @Inject(method = "fill", at = @At("HEAD"), cancellable = true)
    private void antimatter$read(NoiseBiomeResolver resolver, long seed, CallbackInfo ci) {
        try {
            this.antimatter$borders = BiomeBorders.of(resolver, this.minQuartX, this.minQuartY, this.minQuartZ, this.ySize, seed);
        } catch (Throwable t) {
            BiomeBorders.fail(t);
        }
        if (this.antimatter$borders != null) {
            ci.cancel();
        }
    }

    @Inject(method = "fillSection", at = @At("HEAD"), cancellable = true)
    private void antimatter$section(PalettedContainerRO<Holder<Biome>> biomes, int minX, int minY, int minZ, CallbackInfoReturnable<PalettedContainer<Holder<Biome>>> cir) {
        if (this.antimatter$borders != null) {
            cir.setReturnValue(this.antimatter$borders.section(biomes, minY));
        }
    }

    @Inject(method = "getBiome", at = @At("HEAD"), cancellable = true)
    private void antimatter$biome(int x, int y, int z, CallbackInfoReturnable<Holder<Biome>> cir) {
        if (this.antimatter$borders != null) {
            cir.setReturnValue(this.antimatter$borders.biome(x, y, z));
        }
    }
}
