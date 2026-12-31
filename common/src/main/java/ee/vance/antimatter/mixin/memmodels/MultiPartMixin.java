package ee.vance.antimatter.mixin.memmodels;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.memory.MultipartShare;
import net.minecraft.client.renderer.block.model.multipart.MultiPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Function;

/** Inside a bakeModels pass, a multipart is baked once per model state and shared by all its states. */
@Mixin(MultiPart.class)
public abstract class MultiPartMixin {
    @Inject(method = "bake", at = @At("HEAD"), cancellable = true)
    private void antimatter$reuse(ModelBaker baker, Function<Material, TextureAtlasSprite> sprites, ModelState state, net.minecraft.resources.ResourceLocation model, CallbackInfoReturnable<BakedModel> cir) {
        if (!Feature.MEM_MULTIPART.on() || (Object) this.getClass() != MultiPart.class || !MultipartShare.inPass()) {
            return;
        }
        try {
            Object m = MultipartShare.get(this, state);
            if (m != null) {
                cir.setReturnValue((BakedModel) m);
            }
        } catch (Throwable t) {
            Guard.fail(Feature.MEM_MULTIPART, t);
        }
    }

    @Inject(method = "bake", at = @At("RETURN"))
    private void antimatter$keep(ModelBaker baker, Function<Material, TextureAtlasSprite> sprites, ModelState state, net.minecraft.resources.ResourceLocation model, CallbackInfoReturnable<BakedModel> cir) {
        if (!Feature.MEM_MULTIPART.on() || (Object) this.getClass() != MultiPart.class || !MultipartShare.inPass()) {
            return;
        }
        try {
            if (MultipartShare.get(this, state) == null) {
                MultipartShare.put(this, state, cir.getReturnValue());
            }
        } catch (Throwable t) {
            Guard.fail(Feature.MEM_MULTIPART, t);
        }
    }
}
