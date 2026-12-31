package ee.vance.antimatter.mixin.present;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.present.DirectPresent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderSystem.class)
abstract class RenderSystemMixin {
    /** The back buffer is about to be presented: after this it no longer holds the frame. */
    @Inject(method = "flipFrame", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V", remap = false))
    private static void antimatter$beforeSwap(long window, CallbackInfo ci) {
        DirectPresent.beforeSwap();
    }
}
