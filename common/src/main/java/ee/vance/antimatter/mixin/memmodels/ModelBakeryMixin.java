package ee.vance.antimatter.mixin.memmodels;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.memory.MultipartShare;
import net.minecraft.client.resources.model.ModelBakery;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks one bakeModels pass on this thread, inside which multipart bakes are shared (MultipartShare). */
@Mixin(ModelBakery.class)
public abstract class ModelBakeryMixin {
    @Inject(method = "bakeModels", at = @At("HEAD"))
    private void antimatter$begin(ModelBakery.TextureGetter textureGetter, CallbackInfo ci) {
        if (Feature.MEM_MULTIPART.on()) {
            MultipartShare.begin();
        }
    }

    @Inject(method = "bakeModels", at = @At("RETURN"))
    private void antimatter$end(ModelBakery.TextureGetter textureGetter, CallbackInfo ci) {
        MultipartShare.end();
    }
}
