package rip.antimatter.mixin.menu;

import rip.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.inventory.GuiContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(FontRenderer.class)
abstract class PanelInk {
    @ModifyVariable(method = "drawString(Ljava/lang/String;FFIZ)I", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int am$caption(int color) {
        if ((color & 0xffffff) != 0x404040 || !Feature.THEME_GAME.on()) return color;
        return Minecraft.getMinecraft().currentScreen instanceof GuiContainer ? (color & 0xff000000) | 0xe2e2e2 : color;
    }
}
