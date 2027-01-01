package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.early.InstantWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.client.renderer.GameRenderer;
import ee.vance.antimatter.boot.InstantDisplay;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

@Mixin(GameRenderer.class)
abstract class DisplayStart {
    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Overlay;render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
    private void antimatter$cover(Overlay overlay, GuiGraphics graphics, int x, int y, float time, Operation<Void> real) {
        real.call(overlay, graphics, x, y, time);
        if (InstantWindow.showing() && overlay instanceof net.minecraft.client.gui.screens.LoadingOverlay) {
            graphics.flush();
            InstantDisplay.overlay(Minecraft.getInstance());
        }
    }
}
