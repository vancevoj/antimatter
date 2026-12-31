package ee.vance.antimatter.mixin.particlelight;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.fx.ParticleLight;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The particle pass is the window in which a block's light is fixed. */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineLightMixin {
    @Shadow
    protected ClientLevel level;

    @Inject(method = "render", at = @At("HEAD"))
    private void antimatter$lightBegin(CallbackInfo ci) {
        try {
            ParticleLight.begin(this.level);
        } catch (Throwable t) {
            ParticleLight.end();
            Guard.fail(Feature.PARTICLE_LIGHT, t);
        }
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void antimatter$lightEnd(CallbackInfo ci) {
        ParticleLight.end();
    }
}
