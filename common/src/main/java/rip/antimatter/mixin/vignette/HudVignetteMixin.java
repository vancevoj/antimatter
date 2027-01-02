package rip.antimatter.mixin.vignette;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import rip.antimatter.core.Feature;
import rip.antimatter.modern.Shaders;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The dark rim is one picture over the whole window that takes its colour times the picture below away. In full light its
 * colour is 0 (half a minute after the player came into the light), so it takes nothing away and only costs a window full of pixels.
 */
@Mixin(Hud.class)
abstract class HudVignetteMixin {
    @WrapOperation(method = "extractVignette", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blit(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIIII)V"))
    private void antimatter$dark(GuiGraphicsExtractor g, RenderPipeline pipeline, Identifier texture, int x, int y, float u, float v, int w, int h, int tw, int th, int color, Operation<Void> original) {
        if ((color & 0xFFFFFF) == 0 && Feature.GUI_VIGNETTE.on() && Shaders.plainTint) return;
        original.call(g, pipeline, texture, x, y, u, v, w, h, tw, th, color);
    }
}
