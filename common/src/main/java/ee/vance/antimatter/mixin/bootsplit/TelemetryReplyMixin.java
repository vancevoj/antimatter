package ee.vance.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.Replies;
import net.minecraft.client.Minecraft;
import net.minecraft.client.telemetry.ClientTelemetryManager;
import net.minecraft.client.telemetry.TelemetryEventSender;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Whether the game may send its start up events is one of the account's permissions: they are sent (or not) once it is known (see {@link Replies}). */
@Mixin(ClientTelemetryManager.class)
abstract class TelemetryReplyMixin {
    @Shadow @Final private Minecraft minecraft;

    @WrapMethod(method = "getOutsideSessionSender")
    private TelemetryEventSender antimatter$later(Operation<TelemetryEventSender> own) {
        if (!Replies.unknown(minecraft)) return own.call();
        return (type, build) -> Replies.later(minecraft, () -> own.call().send(type, build));
    }
}
