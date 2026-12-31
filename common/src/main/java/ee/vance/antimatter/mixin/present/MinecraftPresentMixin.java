package ee.vance.antimatter.mixin.present;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderTarget;
import ee.vance.antimatter.present.DirectPresent;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Minecraft.class)
abstract class MinecraftPresentMixin {
    /** Frame start: the main target becomes the window's back buffer when that is exact. */
    @WrapOperation(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;bindWrite(Z)V"))
    private void antimatter$start(RenderTarget target, boolean setViewport, Operation<Void> original, @Local(argsOnly = true) boolean renderLevel) {
        DirectPresent.frameStart((Minecraft) (Object) this, target, renderLevel);
        original.call(target, setViewport);
    }

    /** Frame end: the copy to the window is skipped when the frame is already there. */
    @WrapOperation(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen(II)V"))
    private void antimatter$blit(RenderTarget target, int width, int height, Operation<Void> original) {
        if (DirectPresent.endFrame(target, width, height)) {
            return;
        }
        DirectPresent.quiet = true;
        try {
            if (ee.vance.antimatter.probe.Watch.on()) {
                // the blit's GPU time is a statistic (/antimatter): timer queries only while someone looks
                DirectPresent.BLIT.begin();
                original.call(target, width, height);
                DirectPresent.BLIT.end();
            } else {
                original.call(target, width, height);
            }
        } finally {
            DirectPresent.quiet = false;
        }
        DirectPresent.afterVanillaBlit();
    }
}
