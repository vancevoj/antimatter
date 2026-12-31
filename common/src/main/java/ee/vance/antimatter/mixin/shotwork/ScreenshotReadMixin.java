package ee.vance.antimatter.mixin.shotwork;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import ee.vance.antimatter.present.ShotRead;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.io.File;
import java.util.function.Consumer;

/** ui.shotWork, F2: see {@link ShotRead}. */
@Mixin(Screenshot.class)
abstract class ScreenshotReadMixin {
    @WrapMethod(method = "_grab")
    private static void antimatter$later(File dir, @Nullable String name, RenderTarget target, Consumer<Component> done, Operation<Void> original) {
        if (!ShotRead.later(target, () -> original.call(dir, name, target, done))) original.call(dir, name, target, done);
    }

    @WrapOperation(method = "_grab", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Screenshot;takeScreenshot(Lcom/mojang/blaze3d/pipeline/RenderTarget;)Lcom/mojang/blaze3d/platform/NativeImage;"))
    private static NativeImage antimatter$ready(RenderTarget target, Operation<NativeImage> read) {
        NativeImage ready = ShotRead.take();
        return ready != null ? ready : read.call(target);
    }
}
