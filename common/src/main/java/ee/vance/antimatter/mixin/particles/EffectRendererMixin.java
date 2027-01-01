package ee.vance.antimatter.mixin.particles;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.fx.Particles;
import net.minecraft.client.particle.EffectRenderer;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EffectRenderer.class)
abstract class EffectRendererMixin {
    @Inject(method = "renderParticles", at = @At("HEAD")) private void am$begin(Entity e, float partial, CallbackInfo ci) { if (Feature.PARTICLES.on()) Particles.begin(); }
    @Inject(method = "renderParticles", at = @At("RETURN")) private void am$end(Entity e, float partial, CallbackInfo ci) { Particles.end(); }
}
