package rip.antimatter.mixin.shotwork;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import rip.antimatter.modern.ShotWork;
import net.minecraft.client.Screenshot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Consumer;

/** ui.shotWork, see {@link ShotWork}: only who reads the finished copy changes, everything before and after it is the game's. */
@Mixin(Screenshot.class)
abstract class ScreenshotWorkMixin {
    @WrapOperation(method = "takeScreenshot(Lcom/mojang/blaze3d/pipeline/RenderTarget;ILjava/util/function/Consumer;)V", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;copyTextureToBuffer(Lcom/mojang/renderpearl/api/textures/GpuTexture;Lcom/mojang/renderpearl/api/buffers/GpuBuffer;JLjava/lang/Runnable;I)V"))
    private static void antimatter$elsewhere(com.mojang.renderpearl.api.commands.CommandEncoder encoder,
            com.mojang.renderpearl.api.textures.GpuTexture source, GpuBuffer copy, long offset, Runnable read, int level,
            Operation<Void> queue, @Local(argsOnly = true) RenderTarget target, @Local(argsOnly = true) int smaller, @Local(argsOnly = true) Consumer<NativeImage> then) {
        if (offset == 0 && level == 0) read = ShotWork.instead(read, copy, target.width, target.height, smaller, then);
        queue.call(encoder, source, copy, offset, read, level);
    }
}
