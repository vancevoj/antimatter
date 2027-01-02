package rip.antimatter.mixin.base;

import rip.antimatter.early.MenuScreen;
import net.minecraft.client.gui.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiOptions.class)
abstract class SkinPage extends GuiScreen {
    @Unique private GuiButton am$entry;
    @Inject(method = "initGui", at = @At("RETURN"))
    private void am$add(CallbackInfo ci) {
        am$entry = new GuiButton(11635, width / 2 - 155, height / 6 + 42, 150, 20, "Skin Customization...");
        buttonList.add(am$entry);
    }
    @Inject(method = "actionPerformed", at = @At("HEAD"), cancellable = true)
    private void am$open(GuiButton b, CallbackInfo ci) {
        if (b == am$entry && b.enabled) {
            mc.displayGuiScreen(MenuScreen.skin(this));
            ci.cancel();
        }
    }
}
