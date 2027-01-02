package rip.antimatter.mixin.base;

import net.minecraft.client.audio.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Forge can finish a second resource reload before the first OpenAL device has opened. */
@Mixin(SoundManager.class)
abstract class SoundStartup {
    @Unique private Thread am$opening;

    @Inject(method = "reloadSoundSystem", at = @At("HEAD"), cancellable = true)
    private void am$keepOpening(CallbackInfo ci) {
        if (am$opening != null && am$opening.isAlive()) ci.cancel();
    }

    @Redirect(method = "loadSoundSystem", require = 0, at = @At(value = "INVOKE",
            target = "Ljava/lang/Thread;start()V", remap = false))
    private void am$startOnce(Thread worker) {
        am$opening = worker;
        worker.start();
    }
}
