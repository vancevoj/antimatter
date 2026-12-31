package ee.vance.antimatter.mixin.windowclear;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.frame.WindowClear;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Leave outline rendering and blend state alone. Only an empty overlay can skip the last copy. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererOutlineMixin {
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;clear(Z)V"))
    private void antimatter$clearOutline(RenderTarget target, boolean checkError, Operation<Void> clear) {
        if (checkError || !WindowClear.retainOutline(target)) clear.call(target, checkError);
    }

    @WrapOperation(method = "doEntityOutline", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen(IIZ)V"))
    private void antimatter$outline(RenderTarget source, int width, int height, boolean disableBlend, Operation<Void> copy) {
        if (disableBlend || !WindowClear.emptyOutline(source)) {
            copy.call(source, width, height, disableBlend);
            return;
        }
        // Match RenderTarget's state after a blended blit.
        RenderSystem.disableDepthTest();
        RenderSystem.viewport(0, 0, width, height);
        RenderSystem.depthMask(true);
        RenderSystem.colorMask(true, true, true, true);
    }
}
