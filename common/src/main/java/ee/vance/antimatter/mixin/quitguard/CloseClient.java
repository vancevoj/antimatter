package ee.vance.antimatter.mixin.quitguard;

import ee.vance.antimatter.probe.ExitWatch;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class CloseClient {
    @Inject(method = "destroy", at = @At("HEAD"))
    private void antimatter$startGuard(CallbackInfo ci) {
        ExitWatch.start();
    }

    @Inject(method = "destroy", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;close()V"))
    private void antimatter$closing(CallbackInfo ci) {
        ExitWatch.clientClosing();
    }
}
