package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.GlowUi;
import ee.vance.antimatter.blur.MenuBlur;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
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
    @WrapOperation(method = "renderBackground", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/Screen;renderDirtBackground(Lnet/minecraft/client/gui/GuiGraphics;)V"))
    private void antimatter$scene(Screen screen, GuiGraphics graphics, Operation<Void> original) {
        if (GlowUi.on(screen)) MenuBlur.title(screen, graphics);
        else original.call(screen, graphics);
    }

    @Inject(method = "renderBackground", at = @At("RETURN"))
    private void antimatter$room(GuiGraphics g, CallbackInfo ci) {
        Screen s = (Screen) (Object) this;
        if (!GlowUi.on(s)) return;
        var m = Minecraft.getInstance();
        double to = 1 / m.getWindow().getGuiScale();
        GlowUi.room(g, s.width, s.height, (int) (m.mouseHandler.xpos() * to), (int) (m.mouseHandler.ypos() * to));
    }
}
