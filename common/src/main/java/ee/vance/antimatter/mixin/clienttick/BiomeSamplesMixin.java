package ee.vance.antimatter.mixin.clienttick;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.BiomeSamples;
import it.unimi.dsi.fastutil.objects.Reference2DoubleArrayMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.attribute.SpatialAttributeInterpolator;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SpatialAttributeInterpolator.class)
abstract class BiomeSamplesMixin {
    @Shadow @Final private Reference2DoubleArrayMap<EnvironmentAttributeMap> weightsBySource;
    @Unique private BiomeSamples.Memory antimatter$memory;

    @Inject(method = "clear", at = @At("HEAD"))
    private void antimatter$forget(CallbackInfo ci) {
        if (antimatter$memory != null) antimatter$memory.forget();
    }

    @Inject(method = "sampleBiomes", at = @At("HEAD"), cancellable = true)
    private void antimatter$sections(BiomeResolver resolver, Vec3 position, CallbackInfoReturnable<SpatialAttributeInterpolator> cir) {
        if (!(resolver instanceof ClientLevel level) || !Feature.CLIENT_BIOMES.on()) return;
        if (antimatter$memory == null) antimatter$memory = new BiomeSamples.Memory();
        if (!BiomeSamples.sample(level, position, antimatter$memory, weightsBySource)) return;
        cir.setReturnValue((SpatialAttributeInterpolator) (Object) this);
    }
}
