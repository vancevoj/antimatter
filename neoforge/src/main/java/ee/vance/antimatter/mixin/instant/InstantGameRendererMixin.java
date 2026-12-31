package ee.vance.antimatter.mixin.instant;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.boot.InstantHome;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The recorded home screen is drawn over the loading screen; the real title screen takes over at an identical frame. */
@Mixin(GameRenderer.class)
public abstract class InstantGameRendererMixin {
    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Overlay;render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
    private void antimatter$overlay(Overlay overlay, GuiGraphics g, int mouseX, int mouseY, float partial, Operation<Void> original) {
        InstantHome.renderOverlay(overlay, g, () -> original.call(overlay, g, mouseX, mouseY, partial));
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/client/ClientHooks;drawScreen(Lnet/minecraft/client/gui/screens/Screen;Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
    private void antimatter$screen(Screen screen, GuiGraphics g, int mouseX, int mouseY, float partial, Operation<Void> original) {
        InstantHome.aroundScreen(() -> original.call(screen, g, mouseX, mouseY, partial), screen, g, mouseX, mouseY, partial);
    }
}
