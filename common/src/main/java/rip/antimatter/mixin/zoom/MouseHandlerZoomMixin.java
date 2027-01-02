package rip.antimatter.mixin.zoom;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.MouseHandler;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rip.antimatter.client.Zoom;

/** The wheel and the slow camera while zooming. */
@Mixin(MouseHandler.class)
abstract class MouseHandlerZoomMixin {
    @Inject(method = "handleAccumulatedMovement", at = @At("HEAD"))
    private void antimatter$zoomFrame(CallbackInfo ci) {
        Zoom.frame();
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void antimatter$zoomWheel(long window, double x, double y, CallbackInfo ci) {
        if (Zoom.wheel(y)) ci.cancel();
    }

    // 1.20.1 turns in this same method.
    @ModifyExpressionValue(method = "handleAccumulatedMovement", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Options;smoothCamera:Z", opcode = Opcodes.GETFIELD))
    private boolean antimatter$zoomCamera(boolean game) {
        return game || Zoom.slowCamera();
    }
}
