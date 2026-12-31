package ee.vance.antimatter.mixin.soundlistener;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.Camera;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * sound.listener: the game wakes the sound thread in every frame to tell it where the ears are. At several hundred frames a
 * second that is a core busy for nothing (sound is mixed in blocks of 20 ms) and each time a chance that the woken thread
 * takes the game thread's place. 125 times a second is enough.
 */
@Mixin(SoundEngine.class)
abstract class SoundEngineListenerMixin {
    @Unique
    private long antimatter$told;

    @Inject(method = "updateSource", at = @At("HEAD"), cancellable = true)
    private void antimatter$seldom(Camera camera, CallbackInfo ci) {
        if (!Feature.SOUND_LISTENER.on()) return;
        long now = System.nanoTime();
        if (now - this.antimatter$told < 8_000_000L) ci.cancel();
        else this.antimatter$told = now;
    }
}
