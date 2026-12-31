package ee.vance.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.early.VideoTabs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The middle of a wide control is drawn once instead of repeated, which would also repeat its shading. End caps, handle and hitbox stay the game's. */
@Mixin(GuiGraphicsExtractor.class)
abstract class WideControlMixin {
    @ModifyExpressionValue(method = "blitNineSliceInnerSegment", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/resources/metadata/gui/GuiSpriteScaling$NineSlice;stretchInner()Z"))
    private boolean antimatter$wide(boolean stretch, @Local(argsOnly = true) TextureAtlasSprite sprite) {
        return stretch || Minecraft.getInstance().gui.screen() instanceof VideoSettingsScreen && sprite.contents().name().getNamespace().equals("minecraft")
                && VideoTabs.continuousTrack(sprite.contents().name().getPath());
    }
}
