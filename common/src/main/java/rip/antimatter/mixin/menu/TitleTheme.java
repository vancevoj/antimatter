package rip.antimatter.mixin.menu;

import rip.antimatter.early.Theme;
import rip.antimatter.early.MenuRoutes;
import org.spongepowered.asm.mixin.Shadow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiMainMenu.class)
abstract class TitleTheme implements MenuRoutes.FirstTitle {
    @Shadow private String splashText;
    @Shadow private float panoramaTimer;

    @Override public void am$continueTitle(String words, int ticks) {
        if (!words.isEmpty()) splashText = words;
        panoramaTimer = ticks;
    }

    @Inject(method = "drawScreen", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiMainMenu;drawGradientRect(IIIIII)V",
            ordinal = 1, shift = At.Shift.AFTER))
    private void am$dark(int x, int y, float tick, CallbackInfo ci) {
        Theme.title(Minecraft.getMinecraft(), x, y);
    }

    @Inject(method = "drawScreen", at = @At("RETURN"))
    private void am$fade(CallbackInfo ci) { Theme.finish(Minecraft.getMinecraft()); }
}
