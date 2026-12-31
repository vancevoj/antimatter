package ee.vance.antimatter.mixin.drc;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.drc.Drc;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderSystem.class)
abstract class RenderSystemDrcMixin {
    @Inject(method = "flipFrame", at = @At("HEAD"))
    private static void antimatter$drcFlipHead(long window, CallbackInfo ci) {
        Drc.flipHead();
    }

    /** After vanilla's poll, right before the swap: the late latch. */
    @Inject(method = "flipFrame", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V", remap = false))
    private static void antimatter$drcBeforeSwap(long window, CallbackInfo ci) {
        Drc.beforeSwap();
    }

    @Inject(method = "flipFrame", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V", remap = false, shift = At.Shift.AFTER))
    private static void antimatter$drcAfterSwap(long window, CallbackInfo ci) {
        Drc.afterSwap();
    }

    /** Frame generation's present thread owns the window: the frame is handed to it instead of swapped. */
    @WrapWithCondition(method = "flipFrame", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V", remap = false))
    private static boolean antimatter$fgSwapGate(long window) {
        return ee.vance.antimatter.fg.FrameGen.swapGate();
    }
}
