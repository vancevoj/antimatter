package ee.vance.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.client.Dark;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Every picture and every word of the interface goes through here (see {@link Dark}). Before the code that collects them. */
@Mixin(value = GuiGraphics.class, priority = 1500)
abstract class DarkMixin {
    @ModifyVariable(method = {"innerBlit(Lnet/minecraft/resources/ResourceLocation;IIIIIFFFF)V", "innerBlit(Lnet/minecraft/resources/ResourceLocation;IIIIIFFFFFFFF)V"}, at = @At("HEAD"), argsOnly = true)
    private ResourceLocation antimatter$picture(ResourceLocation id) {
        return Dark.picture(id);
    }

    @ModifyExpressionValue(method = {"blitSprite(Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;IIIII)V", "blitSprite(Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;IIIIIIIII)V"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;atlasLocation()Lnet/minecraft/resources/ResourceLocation;"))
    private ResourceLocation antimatter$sprite(ResourceLocation id, @Local(argsOnly = true) TextureAtlasSprite s) {
        return Dark.on() ? Dark.sprite(s) : id;
    }

    @ModifyVariable(method = {"drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)I", "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)I"}, at = @At("HEAD"), argsOnly = true, ordinal = 2)
    private int antimatter$words(int colour) {
        return Dark.text(colour);
    }
}
