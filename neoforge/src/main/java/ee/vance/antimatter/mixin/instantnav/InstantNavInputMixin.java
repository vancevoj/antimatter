package ee.vance.antimatter.mixin.instantnav;

import ee.vance.antimatter.boot.InstantNavHandOver;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The mouse wheel goes to the early menus while one is open (after the window hand-over, before the real title). */
@Mixin(MouseHandler.class)
public abstract class InstantNavInputMixin {
    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void antimatter$scroll(long window, double xOffset, double yOffset, CallbackInfo ci) {
        if (InstantNavHandOver.scroll(yOffset)) {
            ci.cancel();
        }
    }
}
