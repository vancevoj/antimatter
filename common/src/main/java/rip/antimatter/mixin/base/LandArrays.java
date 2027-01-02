package rip.antimatter.mixin.base;

import rip.antimatter.land.LandWorker;
import net.minecraft.world.gen.layer.IntCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(IntCache.class)
abstract class LandArrays {
    @Inject(method = "getIntCache", at = @At("HEAD"), cancellable = true)
    private static void am$borrow(int count, CallbackInfoReturnable<int[]> ci) {
        Thread t = Thread.currentThread();
        if (t instanceof LandWorker) ci.setReturnValue(((LandWorker) t).take(count));
    }

    @Inject(method = "resetIntCache", at = @At("HEAD"), cancellable = true)
    private static void am$reset(CallbackInfo ci) {
        Thread t = Thread.currentThread();
        if (t instanceof LandWorker) {
            ((LandWorker) t).reset();
            ci.cancel();
        }
    }
}
