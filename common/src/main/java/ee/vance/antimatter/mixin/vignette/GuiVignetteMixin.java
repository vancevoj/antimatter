package ee.vance.antimatter.mixin.vignette;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.hud.Vignette;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The vignette's full-screen draw, left out while it changes no colour (see {@link Vignette}). */
@Mixin(Gui.class)
public abstract class GuiVignetteMixin {
    @WrapOperation(method = "renderVignette", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lnet/minecraft/resources/ResourceLocation;IIIFFIIII)V"))
    private void antimatter$vignette(GuiGraphics g, ResourceLocation loc, int x, int y, int z, float u, float v, int w, int h, int tw, int th,
                                     Operation<Void> original) {
        if (Vignette.noOp()) {
            // what the blit sets besides drawing
            RenderSystem.setShaderTexture(0, loc);
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            Vignette.skipped();
            return;
        }
        original.call(g, loc, x, y, z, u, v, w, h, tw, th);
    }
}
