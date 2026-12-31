package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.GlowUi;
import ee.vance.antimatter.client.VideoList;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lists of these screens stand in the room itself, between two lines of light. The rows of Video Settings stand closer in a low window. */
@Mixin(AbstractSelectionList.class)
abstract class GlowListMixin implements VideoList.Rows {
    @Shadow @Final @Mutable protected int itemHeight;

    @Override
    public void antimatter$rowHeight(int height) {
        itemHeight = height;
    }

    @Inject(method = "renderListBackground", at = @At("HEAD"), cancellable = true)
    private void antimatter$clear(GuiGraphics g, CallbackInfo ci) {
        if (GlowUi.on()) ci.cancel();
    }

    @Inject(method = "renderListSeparators", at = @At("HEAD"), cancellable = true)
    private void antimatter$rules(GuiGraphics g, CallbackInfo ci) {
        if (!GlowUi.on()) return;
        AbstractWidget list = (AbstractWidget) (Object) this;
        GlowUi.rule(g, list.getX(), list.getY() - 1, list.getWidth());
        GlowUi.rule(g, list.getX(), list.getBottom(), list.getWidth());
        ci.cancel();
    }
}
