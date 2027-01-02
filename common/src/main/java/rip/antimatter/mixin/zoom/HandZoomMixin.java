package rip.antimatter.mixin.zoom;

import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rip.antimatter.client.Zoom;

/** No hands and nothing in them while the key for the zoom is held. */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class HandZoomMixin {
    @Inject(method = "submitHandsWithItems", at = @At("HEAD"), cancellable = true)
    private void antimatter$noHands(CallbackInfo ci) {
        if (Zoom.hidesHands()) ci.cancel();
    }
}
