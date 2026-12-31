package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.boot.InstantHome;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A click made on the early screen already sounded: when it runs on the real button, that button stays quiet. */
@Mixin(AbstractWidget.class)
public abstract class InstantClickMuteMixin {
    @Inject(method = "playDownSound", at = @At("HEAD"), cancellable = true, require = 0)
    private void antimatter$alreadyClicked(CallbackInfo ci) {
        if (InstantHome.clickAlreadySounded()) {
            ci.cancel();
        }
    }
}
