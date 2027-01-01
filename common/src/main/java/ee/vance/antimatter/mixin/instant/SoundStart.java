package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.early.InstantWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.sounds.SoundEngine;
import ee.vance.antimatter.early.Instant;

@Mixin(SoundEngine.class)
abstract class SoundStart {
    @Inject(method = "loadLibrary", at = @At("HEAD"))
    private void antimatter$silence(CallbackInfo ci) {
        if (InstantWindow.showing()) Instant.realSoundStarting();
    }
}
