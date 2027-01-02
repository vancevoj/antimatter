package rip.antimatter.mixin.base;

import rip.antimatter.capes.CapeScreen;
import net.minecraft.client.gui.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiCustomizeSkin.class)
abstract class SkinPage extends GuiScreen {
    @Unique private GuiButton am$entry;
    @Inject(method = "initGui", at = @At("RETURN"))
    private void am$add(CallbackInfo ci) {
        for (GuiButton b : buttonList) if (b.id == 200) {
            int y = Math.min(b.yPosition, height - 49);
            b.yPosition = y + 24;
            am$entry = new GuiButton(11635, width / 2 - 155, y, 310, 20, "Antimatter Capes...");
            buttonList.add(am$entry);
            return;
        }
    }
    @Inject(method = "actionPerformed", at = @At("HEAD"), cancellable = true)
    private void am$open(GuiButton b, CallbackInfo ci) {
        if (b == am$entry && b.enabled) {
            mc.displayGuiScreen(new CapeScreen(this, null));
            ci.cancel();
        }
    }
}
