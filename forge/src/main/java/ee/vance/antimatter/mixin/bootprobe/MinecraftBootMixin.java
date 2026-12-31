package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.boot.BootClock;
import ee.vance.antimatter.boot.BootHooks;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Client side boot and world marks. */
@Mixin(Minecraft.class)
public abstract class MinecraftBootMixin {
    @Inject(method = "destroy", at = @At("HEAD"), require = 0)
    private void antimatter$cleanExit(CallbackInfo ci) {
        ee.vance.antimatter.boot.cache.ClassCache.cleanExit();
    }

    // Only start the client close timeout after disconnect and screen removal have returned.
    @Inject(method = "destroy", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;close()V"), require = 0)
    private void antimatter$closingClient(CallbackInfo ci) {
    }

    @Inject(method = "onGameLoadFinished", at = @At("HEAD"), require = 0)
    private void antimatter$loaded(CallbackInfo ci) {
        BootClock.mark("client.loadFinished");
    }

    @Inject(method = "runTick", at = @At("HEAD"), require = 0)
    private void antimatter$tick(boolean renderLevel, CallbackInfo ci) {
        BootHooks.frame((Minecraft) (Object) this);
    }

    @Inject(method = "doWorldLoad", at = @At("HEAD"), require = 0)
    private void antimatter$worldLoad(CallbackInfo ci) {
        BootClock.world("client.startServer");
    }

    @Inject(method = "doWorldLoad", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/LevelLoadingScreen;<init>(Lnet/minecraft/server/level/progress/StoringChunkProgressListener;)V"), require = 0)
    private void antimatter$worldScreen(CallbackInfo ci) {
        BootClock.world("client.levelLoadingScreen");
    }

    @Inject(method = "doWorldLoad", at = @At("TAIL"), require = 0)
    private void antimatter$worldConnect(CallbackInfo ci) {
        BootClock.world("client.connect");
    }
}
