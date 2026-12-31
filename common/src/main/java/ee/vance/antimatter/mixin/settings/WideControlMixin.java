package ee.vance.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.early.VideoTabs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Keep native end caps, handle and hitbox. Only the horizontal middle of a wide control changes. */
@Mixin(GuiGraphics.class)
abstract class WideControlMixin {
    @Shadow abstract void innerBlit(ResourceLocation atlas, int left, int right, int top, int bottom, int z,
                                   float u0, float u1, float v0, float v1);

    // The first tile call is the full-height strip between the left and right edges.
    @WrapOperation(method = "blitNineSlicedSprite", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/gui/GuiGraphics;blitTiledSprite(Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;IIIIIIIIIII)V"))
    private void antimatter$wideControl(GuiGraphics gui, TextureAtlasSprite sprite, int x, int y, int z,
            int width, int height, int u, int v, int tileWidth, int tileHeight, int sw, int sh, Operation<Void> draw) {
        if (width > tileWidth && tileWidth > 0 && height == sh && tileHeight == sh && v == 0
                && Minecraft.getInstance().screen instanceof VideoSettingsScreen
                && sprite.contents().name().getNamespace().equals("minecraft")
                && VideoTabs.continuousTrack(sprite.contents().name().getPath())) {
            innerBlit(sprite.atlasLocation(), x, x + width, y, y + height, z,
                    sprite.getU((float) u / sw), sprite.getU((float) (u + tileWidth) / sw),
                    sprite.getV(0), sprite.getV(1));
            return;
        }
        draw.call(gui, sprite, x, y, z, width, height, u, v, tileWidth, tileHeight, sw, sh);
    }
}
