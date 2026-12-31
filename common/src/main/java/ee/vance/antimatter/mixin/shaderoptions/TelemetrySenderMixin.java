package ee.vance.antimatter.mixin.shaderoptions;

import net.minecraft.client.telemetry.ClientTelemetryManager;
import net.minecraft.client.telemetry.TelemetryEventSender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Covers both outside-session and world-session events before a network sender can be created. */
@Mixin(ClientTelemetryManager.class)
abstract class TelemetrySenderMixin {
    @Inject(method = "createEventSender", at = @At("HEAD"), cancellable = true, require = 1)
    private void antimatter$disabled(CallbackInfoReturnable<TelemetryEventSender> cir) {
        cir.setReturnValue(TelemetryEventSender.DISABLED);
    }
}
