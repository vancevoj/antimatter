package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.InventoryDimming;
import ee.vance.antimatter.core.Config;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Screen.class)
abstract class InventoryDimmingMixin {
    @Unique
    private int antimatter$shade(int color) {
        int level = Config.inventoryDimming;
        return level != 50 && (Object) this instanceof AbstractContainerScreen<?>
                ? InventoryDimming.shade(color, level) : color;
    }

    @ModifyArg(method = "renderTransparentBackground", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;fillGradient(IIIIII)V"), index = 4)
    private int antimatter$inventoryTop(int color) {
        return antimatter$shade(color);
    }

    @ModifyArg(method = "renderTransparentBackground", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;fillGradient(IIIIII)V"), index = 5)
    private int antimatter$inventoryBottom(int color) {
        return antimatter$shade(color);
    }
}
