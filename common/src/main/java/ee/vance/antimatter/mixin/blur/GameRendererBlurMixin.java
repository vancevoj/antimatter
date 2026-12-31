package ee.vance.antimatter.mixin.blur;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.blur.BlurCache;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.PostChain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The menu blur's six passes: run, or replaced by the kept blur when the GPU finds the input unchanged. */
@Mixin(GameRenderer.class)
abstract class GameRendererBlurMixin {
    @WrapOperation(method = "processBlurEffect", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/PostChain;process(F)V"))
    private void antimatter$blur(PostChain chain, float partialTick, Operation<Void> original) {
        BlurCache.process(chain, () -> original.call(chain, partialTick));
    }
}
