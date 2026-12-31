package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.boot.BootClock;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(IntegratedServer.class)
public abstract class IntegratedServerMixin {
    @Inject(method = "initServer", at = @At("HEAD"), require = 0)
    private void antimatter$init(CallbackInfoReturnable<Boolean> cir) {
        BootClock.world("server.init");
    }

    @Inject(method = "initServer", at = @At("RETURN"), require = 0)
    private void antimatter$initEnd(CallbackInfoReturnable<Boolean> cir) {
        BootClock.world("server.init.end");
    }

    @Inject(method = "tickServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/server/IntegratedServer;saveEverything(ZZZ)Z"), require = 0)
    private void antimatter$pauseSave(java.util.function.BooleanSupplier t, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        ee.vance.antimatter.join.JoinMarks.mark("server.pauseSave");
    }

    @Inject(method = "tickServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/server/IntegratedServer;saveEverything(ZZZ)Z", shift = At.Shift.AFTER), require = 0)
    private void antimatter$pauseSaveEnd(java.util.function.BooleanSupplier t, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        ee.vance.antimatter.join.JoinMarks.mark("server.pauseSave.end");
    }
}
