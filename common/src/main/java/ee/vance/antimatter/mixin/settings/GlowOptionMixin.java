package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.GlowUi;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A control knows which setting it belongs to. */
@Mixin(OptionInstance.class)
abstract class GlowOptionMixin {
    @Inject(method = "createButton(Lnet/minecraft/client/Options;IIILnet/minecraft/client/OptionInstance$ValueUpdateListener;)Lnet/minecraft/client/gui/components/AbstractWidget;", at = @At("RETURN"))
    private void antimatter$mine(Options options, int x, int y, int width, OptionInstance.ValueUpdateListener<?> changed, CallbackInfoReturnable<AbstractWidget> cir) {
        if (cir.getReturnValue() instanceof GlowUi.Look look) look.antimatter$option((OptionInstance<?>) (Object) this);
    }
}
