package ee.vance.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.core.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The blur of a frame has one radius: the inventory's own while a container screen is open. */
@Mixin(Options.class)
abstract class OptionsBlurMixin {
    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;getMenuBackgroundBlurriness()I"))
    private int antimatter$radius(int menus) {
        return Config.inventoryBlur > 0 && Minecraft.getInstance().gui.screen() instanceof AbstractContainerScreen<?> ? Config.inventoryBlur : menus;
    }
}
