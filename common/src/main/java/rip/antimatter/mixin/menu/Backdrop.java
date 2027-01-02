package rip.antimatter.mixin.menu;

import rip.antimatter.early.Theme;
import net.minecraft.client.gui.GuiScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiScreen.class)
abstract class Backdrop {
    @Inject(method = "drawWorldBackground", at = @At("HEAD"), cancellable = true)
    private void am$dim(int tint, CallbackInfo ci) {
        if (Theme.background((GuiScreen) (Object) this)) ci.cancel();
    }
}
