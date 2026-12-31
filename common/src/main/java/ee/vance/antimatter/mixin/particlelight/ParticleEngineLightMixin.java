package ee.vance.antimatter.mixin.particlelight;

import ee.vance.antimatter.fx.ParticleLight;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While all particles are read for a frame, a block's light is fixed. */
@Mixin(ParticleEngine.class)
abstract class ParticleEngineLightMixin {
    @Shadow protected ClientLevel level;

    @Inject(method = "extract", at = @At("HEAD"))
    private void antimatter$begin(CallbackInfo ci) {
        ParticleLight.begin(level);
    }

    @Inject(method = "extract", at = @At("RETURN"))
    private void antimatter$end(CallbackInfo ci) {
        ParticleLight.end();
    }
}
