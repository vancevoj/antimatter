package rip.antimatter.mixin.instant;

import rip.antimatter.early.InstantWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.sounds.SoundEngine;
import rip.antimatter.early.Instant;

@Mixin(SoundEngine.class)
abstract class SoundStart {
    @Inject(method = "loadLibrary", at = @At("HEAD"))
    private void antimatter$silence(CallbackInfo ci) {
        if (InstantWindow.showing()) Instant.realSoundStarting();
    }
}
