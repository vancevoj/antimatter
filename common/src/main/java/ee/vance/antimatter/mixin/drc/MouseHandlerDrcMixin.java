package ee.vance.antimatter.mixin.drc;

import ee.vance.antimatter.drc.Drc;
import ee.vance.antimatter.drc.DrcMouse;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
abstract class MouseHandlerDrcMixin implements DrcMouse {
    @Shadow private double accumulatedDX;
    @Shadow private double accumulatedDY;

    @Unique private double antimatter$drcBeforeX;
    @Unique private double antimatter$drcBeforeY;

    @Inject(method = "onMove", at = @At("HEAD"))
    private void antimatter$drcMoveHead(long window, double x, double y, CallbackInfo ci) {
        this.antimatter$drcBeforeX = this.accumulatedDX;
        this.antimatter$drcBeforeY = this.accumulatedDY;
    }

    /** A report that will turn the camera: its arrival, for mouse-to-present latency. */
    // 1.20.1 turns and clears both deltas inside onMove, before returning to the event loop.
    @Inject(method = "onMove", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/MouseHandler;handleAccumulatedMovement()V"))
    private void antimatter$drcMoveTail(long window, double x, double y, CallbackInfo ci) {
        if (this.accumulatedDX != this.antimatter$drcBeforeX || this.accumulatedDY != this.antimatter$drcBeforeY) {
            Drc.onMouseReport(System.nanoTime(), this.accumulatedDX - this.antimatter$drcBeforeX);
        }
    }

    @Inject(method = "handleAccumulatedMovement", at = @At("HEAD"))
    private void antimatter$drcBeforeTurn(CallbackInfo ci) {
        Drc.beforeTurn(this.accumulatedDX, this.accumulatedDY);
    }

    @Inject(method = "handleAccumulatedMovement", at = @At("RETURN"))
    private void antimatter$drcAfterTurn(CallbackInfo ci) {
        Drc.afterTurn();
    }

    @Override
    public double antimatter$drcDX() {
        return this.accumulatedDX;
    }

    @Override
    public double antimatter$drcDY() {
        return this.accumulatedDY;
    }
}
