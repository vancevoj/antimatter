package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.InventoryBlur;
import ee.vance.antimatter.core.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerScreen.class)
abstract class InventoryBackgroundMixin {
    // Standard containers draw a transparent gradient here, bypassing Screen's normal menu blur.
    @Inject(method = "renderBackground", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/AbstractContainerScreen;renderTransparentBackground(Lnet/minecraft/client/gui/GuiGraphics;)V"))
    private void antimatter$inventoryBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        int radius = Config.inventoryBlur;
        if (radius == 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == (Object) this && mc.level != null && mc.gameRenderer instanceof InventoryBlur.Renderer renderer) {
            renderer.antimatter$blurInventory(radius, partialTick);
        }
    }
}
