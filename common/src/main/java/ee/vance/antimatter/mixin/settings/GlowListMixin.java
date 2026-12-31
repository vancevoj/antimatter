package ee.vance.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.client.VideoList;
import ee.vance.antimatter.client.GlowUi;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.client.gui.components.AbstractSelectionList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

/** Only VideoList changes its spacing. Its background is drawn by WidgetList on this client. */
@Mixin(AbstractSelectionList.class)
abstract class GlowListMixin implements VideoList.Rows {
    @Shadow @Final @Mutable protected int itemHeight;

    @Override
    public void antimatter$rowHeight(int height) {
        itemHeight = height;
    }

    /** Track, thumb and its old one pixel highlight, in that order. */
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;fill(IIIII)V"))
    private void antimatter$scroll(GuiGraphics g, int x, int y, int right, int bottom, int color, Operation<Void> draw) {
        if (GlowUi.on()) {
            if (color == 0xff000000 || color == 0xff808080) {
                GlowUi.sprite(g, color == 0xff000000 ? "widget/scroller_background" : "widget/scroller",
                        x, y, right - x, bottom - y);
                return;
            }
            if (color == 0xffc0c0c0) return;
        }
        draw.call(g, x, y, right, bottom, color);
    }
}
