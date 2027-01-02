package rip.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import rip.antimatter.client.Dark;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Every picture and every word of the interface goes through here (see {@link Dark}). Before the code that collects them. */
@Mixin(value = GuiGraphicsExtractor.class, priority = 1500)
abstract class DarkMixin {
    @ModifyVariable(method = "innerBlit(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIIFFFFI)V", at = @At("HEAD"), argsOnly = true)
    private Identifier antimatter$picture(Identifier id) {
        return Dark.picture(id);
    }

    @ModifyExpressionValue(method = {"blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;IIIII)V",
            "blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;IIIIIIIII)V", "blitTiledSprite", "blitNineSliceInnerSegment"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;atlasLocation()Lnet/minecraft/resources/Identifier;"))
    private Identifier antimatter$sprite(Identifier id, @Local(argsOnly = true) TextureAtlasSprite s) {
        return Dark.on() ? Dark.sprite(s) : id;
    }

    @ModifyVariable(method = "text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V", at = @At("HEAD"), argsOnly = true, ordinal = 2)
    private int antimatter$words(int colour) {
        return Dark.text(colour);
    }
}
