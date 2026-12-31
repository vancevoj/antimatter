package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.GlowUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Scroll bar and search field of Video Settings. */
@Mixin(GuiGraphicsExtractor.class)
abstract class GlowSpritesMixin {
    @Inject(method = "blitSprite(Lnet/minecraft/client/gui/GuiPipeline;Lnet/minecraft/resources/Identifier;IIII)V", at = @At("HEAD"), cancellable = true)
    private void antimatter$glow(GuiPipeline pipeline, Identifier sprite, int x, int y, int width, int height, CallbackInfo ci) {
        if (sprite.getPath().startsWith("widget/") && sprite.getNamespace().equals("minecraft") && GlowUi.on()
                && GlowUi.sprite((GuiGraphicsExtractor) (Object) this, sprite.getPath(), x, y, width, height)) ci.cancel();
    }
}
