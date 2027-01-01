package ee.vance.antimatter.mixin.instantnav;

import ee.vance.antimatter.boot.InstantNavHandOver;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keys and typed characters go to the early menus while one is open (Escape, arrows, the search and address fields). */
@Mixin(KeyboardHandler.class)
public abstract class InstantNavKeyMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void antimatter$key(long window, int key, int scancode, int action, int modifiers, CallbackInfo ci) {
        if (InstantNavHandOver.key(key, scancode, action, modifiers)) {
            ci.cancel();
        }
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void antimatter$chr(long window, int codePoint, int modifiers, CallbackInfo ci) {
        if (InstantNavHandOver.chr(codePoint)) {
            ci.cancel();
        }
    }
}
