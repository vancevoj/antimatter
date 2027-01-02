package rip.antimatter.mixin.instant;

import rip.antimatter.start.TitleShots;
import net.minecraft.client.gui.components.AbstractWidget;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** How every button looks with the mouse on it, for the picture of the title. */
@Mixin(AbstractWidget.class)
abstract class WidgetShotMixin {
    @Shadow protected boolean isHovered;

    @Inject(method = "extractRenderState", at = @At(value = "FIELD", target = "Lnet/minecraft/client/gui/components/AbstractWidget;isHovered:Z", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER))
    private void antimatter$lit(CallbackInfo ci) {
        if (TitleShots.lit()) isHovered = true;
    }

    @Inject(method = "extractTooltipForNextRenderPass", at = @At("HEAD"), cancellable = true)
    private void antimatter$noHint(CallbackInfo ci) {
        if (TitleShots.busy()) ci.cancel();
    }
}
