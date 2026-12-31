package ee.vance.antimatter.mixin.setuplock;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.SetupLock;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;

/** One write at a time into {@code ParticleEngine}'s shared map from NeoForge's parallel loading steps (see SetupLock). */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineLockMixin {
    @WrapMethod(method = "register(Lnet/minecraft/core/particles/ParticleType;Lnet/minecraft/client/particle/ParticleProvider;)V", require = 0)
    private void antimatter$lock1(net.minecraft.core.particles.ParticleType<?> type, net.minecraft.client.particle.ParticleProvider<?> provider, Operation<Void> original) {
        boolean held = SetupLock.enter(SetupLock.Site.PARTICLE_PROVIDERS);
        try {
            original.call(type, provider);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }

    @WrapMethod(method = "register(Lnet/minecraft/core/particles/ParticleType;Lnet/minecraft/client/particle/ParticleProvider$Sprite;)V", require = 0)
    private void antimatter$lock2(net.minecraft.core.particles.ParticleType<?> type, net.minecraft.client.particle.ParticleProvider.Sprite<?> sprite, Operation<Void> original) {
        boolean held = SetupLock.enter(SetupLock.Site.PARTICLE_PROVIDERS);
        try {
            original.call(type, sprite);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }

    @WrapMethod(method = "register(Lnet/minecraft/core/particles/ParticleType;Lnet/minecraft/client/particle/ParticleEngine$SpriteParticleRegistration;)V", require = 0)
    private void antimatter$lock3(net.minecraft.core.particles.ParticleType<?> type, net.minecraft.client.particle.ParticleEngine.SpriteParticleRegistration<?> registration, Operation<Void> original) {
        boolean held = SetupLock.enter(SetupLock.Site.PARTICLE_PROVIDERS);
        try {
            original.call(type, registration);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }
}
