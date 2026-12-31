package ee.vance.antimatter.mixin.pacing;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.pipeline.RenderCall;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.frame.FramePoll;
import ee.vance.antimatter.frame.ScreenClock;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.ConcurrentLinkedQueue;

@Mixin(value = RenderSystem.class, remap = false)
abstract class RenderSystemPacingMixin {
    @Shadow @Final private static ConcurrentLinkedQueue<RenderCall> recordingQueue;

    @WrapWithCondition(method = "flipFrame", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;pollEvents()V", ordinal = 0))
    private static boolean antimatter$beforePoll(long window) {
        return FramePoll.beforeSwapPoll(window, recordingQueue.isEmpty());
    }

    @Inject(method = "flipFrame", require = 0, at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V"))
    private static void antimatter$swap(long window, CallbackInfo ci) {
        ScreenClock.beforeSwap();
    }

    @Inject(method = "flipFrame", require = 0, at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V", shift = At.Shift.AFTER))
    private static void antimatter$swapped(long window, CallbackInfo ci) {
        ScreenClock.afterSwap();
    }

    @Inject(method = "flipFrame", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;pollEvents()V", ordinal = 0, shift = At.Shift.AFTER))
    private static void antimatter$firstPollDone(long window, CallbackInfo ci) {
        FramePoll.afterFirstPoll();
    }

    @Inject(method = "flipFrame", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;pollEvents()V", ordinal = 1))
    private static void antimatter$secondPollStart(long window, CallbackInfo ci) {
        FramePoll.beforeSecondPoll();
    }

    @Inject(method = "flipFrame", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;pollEvents()V", ordinal = 1, shift = At.Shift.AFTER))
    private static void antimatter$afterPoll(long window, CallbackInfo ci) {
        FramePoll.afterSwapPoll(window);
    }
}
