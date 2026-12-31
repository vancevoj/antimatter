package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.start.StartHand;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keys and letters go to the early title's open menu while the game loads. The keys above the numbers (F2, F11...) and the one for full screen stay the game's. */
@Mixin(KeyboardHandler.class)
abstract class KeyboardStartMixin {
    @Shadow @Final private Minecraft minecraft;

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void antimatter$key(long window, int action, KeyEvent event, CallbackInfo ci) {
        int k = event.key();
        if ((k < 58 || k > 69) && !minecraft.options.keyFullscreen.matches(event) && StartHand.key(minecraft, k, action != 0)) ci.cancel();
    }

    @Inject(method = "textInput", at = @At("HEAD"), cancellable = true)
    private void antimatter$text(long window, String text, CallbackInfo ci) {
        if (StartHand.text(minecraft, text)) ci.cancel();
    }
}
