package rip.antimatter.mixin.menu;

import rip.antimatter.core.Feature;
import rip.antimatter.early.Glow;
import rip.antimatter.early.LiveButtons;
import rip.antimatter.early.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiButton.class)
abstract class ButtonTheme implements LiveButtons.Bounds {
    @Shadow public int xPosition, yPosition;
    @Shadow protected int width, height;
    @Shadow protected boolean hovered;
    @Shadow public boolean visible;
    @Unique private Glow.State am$light;

    @Override public int am$width() { return width; }
    @Override public int am$height() { return height; }

    @Inject(method = "playPressSound", at = @At("HEAD"), cancellable = true)
    private void am$alreadyPlayed(CallbackInfo ci) {
        if (LiveButtons.replaying()) ci.cancel();
    }

    @Inject(method = "drawButton", at = @At("HEAD"), cancellable = true)
    private void am$draw(Minecraft mc, int mouseX, int mouseY, CallbackInfo ci) {
        if (!Feature.THEME_GAME.on() || !visible) return;
        if (am$light == null) am$light = new Glow.State();
        boolean over = mouseX >= xPosition && mouseX < xPosition + width && mouseY >= yPosition && mouseY < yPosition + height;
        Theme.frame(mouseX, mouseY);
        if (Theme.button((GuiButton) (Object) this, am$light, mc, xPosition, yPosition, width, height, over)) {
            hovered = over;
            ci.cancel();
        }
    }
}
