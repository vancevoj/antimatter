package ee.vance.antimatter.mixin.instant;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.boot.InstantHome;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.gui.widget.ModsButton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge's update mark on the Mods button blinks with the wall clock. Its draw is marked so recordings keep both of
 * its looks (the early screen then blinks in step with the real one), and its clock is pinned in recording passes.
 */
@Mixin(ModsButton.class)
public abstract class InstantModsButtonMixin {
    @ModifyExpressionValue(method = "renderWidget", at = @At(value = "INVOKE", target = "Ljava/lang/System;currentTimeMillis()J"), require = 0)
    private long antimatter$blinkClock(long millis) {
        return InstantHome.blinkMillis(millis);
    }

    @WrapOperation(method = "renderWidget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lnet/minecraft/resources/ResourceLocation;IIFFIIII)V"), require = 0)
    private void antimatter$blinkDraw(GuiGraphics g, ResourceLocation tex, int x, int y, float u, float v, int w, int h, int tw, int th,
                                      Operation<Void> original) {
        InstantHome.blinkStart(g);
        try {
            original.call(g, tex, x, y, u, v, w, h, tw, th);
        } finally {
            InstantHome.blinkEnd(g);
        }
    }
}
