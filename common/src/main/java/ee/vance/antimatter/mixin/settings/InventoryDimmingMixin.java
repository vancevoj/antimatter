package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.InventoryDimming;
import ee.vance.antimatter.core.Config;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Inventory dimming and inventory blur: the background behind a container screen in the world. */
@Mixin(Screen.class)
abstract class InventoryDimmingMixin {
    @Unique private boolean antimatter$container() {
        return (Object) this instanceof AbstractContainerScreen<?>;
    }

    @Inject(method = "extractTransparentBackground", at = @At("HEAD"))
    private void antimatter$blur(GuiGraphicsExtractor g, CallbackInfo ci) {
        // The radius follows in OptionsBlurMixin. The game allows one blur per frame, and a screen is the only one that asks for it.
        if (Config.inventoryBlur > 0 && antimatter$container()) g.blurBeforeThisStratum();
    }

    @ModifyArg(method = "extractTransparentBackground", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fillGradient(IIIIII)V"), index = 4)
    private int antimatter$top(int color) {
        return antimatter$shade(color);
    }

    @ModifyArg(method = "extractTransparentBackground", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fillGradient(IIIIII)V"), index = 5)
    private int antimatter$bottom(int color) {
        return antimatter$shade(color);
    }

    @Unique private int antimatter$shade(int color) {
        return Config.inventoryDimming != 50 && antimatter$container() ? InventoryDimming.shade(color, Config.inventoryDimming) : color;
    }
}
