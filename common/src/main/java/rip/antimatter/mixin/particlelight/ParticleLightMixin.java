package rip.antimatter.mixin.particlelight;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.fx.ParticleLight;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Particle light read once per block per particle pass (see {@link ParticleLight}). */
@Mixin(Particle.class)
public abstract class ParticleLightMixin {
    @Shadow @Final protected ClientLevel level;
    @Shadow protected double x;
    @Shadow protected double y;
    @Shadow protected double z;

    @Inject(method = "getLightColor", at = @At("HEAD"), cancellable = true)
    private void antimatter$light(float partialTick, CallbackInfoReturnable<Integer> cir) {
        if (ParticleLight.active(this.level)) {
            try {
                cir.setReturnValue(ParticleLight.light(this.x, this.y, this.z));
            } catch (Throwable t) {
                ParticleLight.end();
                Guard.fail(Feature.PARTICLE_LIGHT, t);
            }
        }
    }
}
