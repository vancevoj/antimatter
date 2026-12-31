package ee.vance.antimatter.mixin.shotwork;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import ee.vance.antimatter.present.ShotRead;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Path;

/** ui.shotWork, the picture of a new world in the world list: see {@link ShotRead}. */
@Mixin(GameRenderer.class)
abstract class WorldPictureMixin {
    @Shadow @Final Minecraft minecraft;

    @Shadow
    protected abstract void takeAutoScreenshot(Path file);

    /** The game wants it now: all sections in view are drawn. */
    @Inject(method = "takeAutoScreenshot", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Screenshot;takeScreenshot(Lcom/mojang/blaze3d/pipeline/RenderTarget;)Lcom/mojang/blaze3d/platform/NativeImage;"), cancellable = true)
    private void antimatter$later(Path file, CallbackInfo ci) {
        if (ShotRead.busy() || ShotRead.later(this.minecraft.getMainRenderTarget(), () -> {
            if (this.minecraft.level != null) this.takeAutoScreenshot(file);
        })) ci.cancel();
    }

    @WrapOperation(method = "takeAutoScreenshot", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Screenshot;takeScreenshot(Lcom/mojang/blaze3d/pipeline/RenderTarget;)Lcom/mojang/blaze3d/platform/NativeImage;"))
    private NativeImage antimatter$ready(RenderTarget target, Operation<NativeImage> read) {
        NativeImage ready = ShotRead.take();
        return ready != null ? ready : read.call(target);
    }
}
