package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.GlowUi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The dark room behind menus, everywhere the game puts its own dark background. */
@Mixin(Screen.class)
abstract class GlowRoomMixin {
    @Inject(method = "renderMenuBackground(Lnet/minecraft/client/gui/GuiGraphics;IIII)V", at = @At("RETURN"))
    private void antimatter$room(GuiGraphics g, int x, int y, int w, int h, CallbackInfo ci) {
        Screen s = (Screen) (Object) this;
        if (!GlowUi.on(s)) return;
        var m = Minecraft.getInstance();
        double to = 1 / m.getWindow().getGuiScale();
        GlowUi.room(g, s.width, s.height, (int) (m.mouseHandler.xpos() * to), (int) (m.mouseHandler.ypos() * to));
    }
}
