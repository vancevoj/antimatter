package ee.vance.antimatter.mixin.mouse;

import ee.vance.antimatter.frame.MouseHooks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
abstract class MouseHandlerMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private double accumulatedDX;
    @Shadow private double accumulatedDY;
    @Shadow private boolean mouseGrabbed;
    @Unique private long antimatter$stamp;
    @Unique private double antimatter$beforeX;
    @Unique private double antimatter$beforeY;

    @Inject(method = "onMove", at = @At("HEAD"))
    private void antimatter$before(long window, double x, double y, double dx, double dy, CallbackInfo ci) {
        antimatter$stamp = MouseHooks.stampFor(x, y);
        antimatter$beforeX = accumulatedDX;
        antimatter$beforeY = accumulatedDY;
    }

    @Inject(method = "onMove", at = @At("RETURN"))
    private void antimatter$moved(long window, double x, double y, double dx, double dy, CallbackInfo ci) {
        MouseHooks.onMoved(antimatter$stamp, accumulatedDX - antimatter$beforeX, accumulatedDY - antimatter$beforeY);
    }

    @Inject(method = "handleAccumulatedMovement", at = @At("HEAD"))
    private void antimatter$take(CallbackInfo ci) {
        double[] d = MouseHooks.resampled(mouseGrabbed && minecraft.player != null && minecraft.gui.screen() == null && minecraft.isWindowActive());
        if (d == null) return;
        accumulatedDX = d[0];
        accumulatedDY = d[1];
    }
}
