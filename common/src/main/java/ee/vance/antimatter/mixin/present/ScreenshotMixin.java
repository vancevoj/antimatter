package ee.vance.antimatter.mixin.present;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import ee.vance.antimatter.present.DirectPresent;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

import java.io.File;
import java.util.function.Consumer;

@Mixin(Screenshot.class)
abstract class ScreenshotMixin {
    /** F2 between frames: the window no longer holds the frame, so take it at the end of the next one. */
    @WrapMethod(method = "grab(Ljava/io/File;Ljava/lang/String;Lcom/mojang/blaze3d/pipeline/RenderTarget;Ljava/util/function/Consumer;)V")
    private static void antimatter$grab(File dir, @Nullable String name, RenderTarget buffer, Consumer<Component> done, Operation<Void> original) {
        ee.vance.antimatter.scale.RenderScale.onScreenshot();
        if (DirectPresent.deferGrab(buffer, () -> original.call(dir, name, buffer, done))) {
            return;
        }
        original.call(dir, name, buffer, done);
    }
}
