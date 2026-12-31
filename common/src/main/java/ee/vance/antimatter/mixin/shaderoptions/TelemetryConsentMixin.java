package ee.vance.antimatter.mixin.shaderoptions;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Local client policy, independent of the stored optional events switch and account flags. */
@Mixin(Minecraft.class)
abstract class TelemetryConsentMixin {
    @Inject(method = "allowsTelemetry", at = @At("HEAD"), cancellable = true, require = 1)
    private void antimatter$noTelemetry(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(false);
    }
}
