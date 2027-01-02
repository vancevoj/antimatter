package rip.antimatter.mixin.base;

import rip.antimatter.early.MenuKey;
import net.minecraft.client.gui.GuiScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiScreen.class)
abstract class OpenKey {
    @Inject(method = "handleKeyboardInput", at = @At("HEAD"), cancellable = true)
    private void am$openingKey(CallbackInfo ci) {
        if (MenuKey.consume(this)) ci.cancel();
    }
}
