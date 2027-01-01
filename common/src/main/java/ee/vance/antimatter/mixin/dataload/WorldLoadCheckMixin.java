package ee.vance.antimatter.mixin.dataload;

import ee.vance.antimatter.core.DataLoadWatch;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(IntegratedServer.class)
abstract class WorldLoadCheckMixin {
    @Inject(method = "initServer", at = @At("RETURN"))
    private void antimatter$started(CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ()) DataLoadWatch.started((IntegratedServer) (Object) this);
    }
}
