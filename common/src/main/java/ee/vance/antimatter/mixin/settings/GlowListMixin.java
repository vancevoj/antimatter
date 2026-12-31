package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.GlowUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lists of these screens stand in the room itself, between two lines of light. */
@Mixin(AbstractSelectionList.class)
abstract class GlowListMixin {
    @Inject(method = "extractListBackground", at = @At("HEAD"), cancellable = true)
    private void antimatter$clear(GuiGraphicsExtractor g, CallbackInfo ci) {
        if (GlowUi.on()) ci.cancel();
    }

    @Inject(method = "extractListSeparators", at = @At("HEAD"), cancellable = true)
    private void antimatter$rules(GuiGraphicsExtractor g, CallbackInfo ci) {
        if (!GlowUi.on()) return;
        AbstractWidget list = (AbstractWidget) (Object) this;
        GlowUi.rule(g, list.getX(), list.getY() - 1, list.getWidth());
        GlowUi.rule(g, list.getX(), list.getBottom(), list.getWidth());
        ci.cancel();
    }
}
