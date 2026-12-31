package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.boot.InstantHome;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clicks while the recorded home screen is up go to it (queued or quit), not to the game (which would grab the mouse). */
@Mixin(MouseHandler.class)
public abstract class InstantMouseMixin {
    @Inject(method = "onPress", at = @At("HEAD"), cancellable = true)
    private void antimatter$press(long window, int button, int action, int mods, CallbackInfo ci) {
        if (InstantHome.press(window, button, action)) {
            ci.cancel();
        }
    }
}
