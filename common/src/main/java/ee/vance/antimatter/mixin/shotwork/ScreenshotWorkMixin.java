package ee.vance.antimatter.mixin.shotwork;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import ee.vance.antimatter.modern.ShotWork;
import net.minecraft.client.Screenshot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Consumer;

/** ui.shotWork, see {@link ShotWork}: only who reads the finished copy changes, everything before and after it is the game's. */
@Mixin(Screenshot.class)
abstract class ScreenshotWorkMixin {
    @WrapOperation(method = "takeScreenshot(Lcom/mojang/blaze3d/pipeline/RenderTarget;ILjava/util/function/Consumer;)V", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;queueFencedTask(Ljava/lang/Runnable;)V"))
    private static void antimatter$elsewhere(Runnable read, Operation<Void> queue, @Local(argsOnly = true) RenderTarget target, @Local(argsOnly = true) int smaller, @Local(argsOnly = true) Consumer<NativeImage> then, @Local GpuBuffer copy) {
        queue.call(ShotWork.instead(read, copy, target.width, target.height, smaller, then));
    }
}
