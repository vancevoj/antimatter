package rip.antimatter.mixin.particles;

import rip.antimatter.core.Feature;
import rip.antimatter.shading.Shaders;
import rip.antimatter.fx.Particles;
import net.minecraft.client.particle.ParticleManager;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleManager.class)
abstract class ParticleManagerMixin {
    @Inject(method = "renderParticles", at = @At("HEAD"))
    private void am$begin(Entity e, float partial, CallbackInfo ci) {
        Shaders.stage("gbuffers_particles", 19);
        if (Feature.PARTICLES.on()) Particles.begin();
    }

    @Inject(method = "renderParticles", at = @At("RETURN"))
    private void am$end(Entity e, float partial, CallbackInfo ci) {
        Particles.end();
        Shaders.stage(null, 0);
    }

    @Inject(method = "renderLitParticles", at = @At("HEAD"))
    private void am$light(CallbackInfo ci) { Shaders.stage("gbuffers_particles", 19); }

    @Inject(method = "renderLitParticles", at = @At("RETURN"))
    private void am$lit(CallbackInfo ci) { Shaders.stage(null, 0); }
}
