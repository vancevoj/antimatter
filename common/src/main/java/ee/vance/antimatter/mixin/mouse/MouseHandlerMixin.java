package ee.vance.antimatter.mixin.mouse;

import ee.vance.antimatter.frame.MouseHooks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.lwjgl.glfw.GLFWCursorPosCallbackI;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private double accumulatedDX;
    @Shadow private double accumulatedDY;
    @Shadow private boolean mouseGrabbed;

    @Unique private long antimatter$stamp;
    @Unique private double antimatter$beforeX;
    @Unique private double antimatter$beforeY;

    @ModifyArg(method = "setup", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/InputConstants;setupMouseCallbacks(JLorg/lwjgl/glfw/GLFWCursorPosCallbackI;Lorg/lwjgl/glfw/GLFWMouseButtonCallbackI;Lorg/lwjgl/glfw/GLFWScrollCallbackI;Lorg/lwjgl/glfw/GLFWDropCallbackI;)V"),
            index = 1)
    private GLFWCursorPosCallbackI antimatter$stampCursor(GLFWCursorPosCallbackI original) {
        MouseHooks.configure();
        return MouseHooks.wrap(original);
    }

    @Inject(method = "onMove", at = @At("HEAD"))
    private void antimatter$beforeMove(long window, double x, double y, CallbackInfo ci) {
        this.antimatter$stamp = MouseHooks.stampFor(x, y);
        this.antimatter$beforeX = this.accumulatedDX;
        this.antimatter$beforeY = this.accumulatedDY;
    }

    // 1.20.1 turns and clears both deltas inside onMove, before returning to the event loop.
    @Inject(method = "onMove", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/MouseHandler;handleAccumulatedMovement()V"))
    private void antimatter$afterMove(long window, double x, double y, CallbackInfo ci) {
        MouseHooks.onMoved(this.antimatter$stamp, this.accumulatedDX - this.antimatter$beforeX, this.accumulatedDY - this.antimatter$beforeY);
    }

    @Inject(method = "handleAccumulatedMovement", at = @At("HEAD"))
    private void antimatter$resample(CallbackInfo ci) {
        boolean camera = this.mouseGrabbed && this.minecraft.screen == null && this.minecraft.isWindowActive() && this.minecraft.player != null;
        double[] d = MouseHooks.resampled(camera);
        if (d != null) {
            this.accumulatedDX = d[0];
            this.accumulatedDY = d[1];
        }
    }
}
