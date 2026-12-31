package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.boot.BootClock;
import net.minecraft.server.Bootstrap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Bootstrap.class)
public abstract class BootstrapMixin {
    @Inject(method = "bootStrap", at = @At("HEAD"), require = 0)
    private static void antimatter$begin(CallbackInfo ci) {
        BootClock.mark("vanilla.bootstrap");
    }

    @Inject(method = "bootStrap", at = @At("RETURN"), require = 0)
    private static void antimatter$end(CallbackInfo ci) {
        BootClock.mark("vanilla.bootstrap.end");
    }
}
