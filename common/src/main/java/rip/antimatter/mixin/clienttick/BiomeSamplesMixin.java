package rip.antimatter.mixin.clienttick;

import rip.antimatter.core.Feature;
import rip.antimatter.modern.BiomeSamples;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.attribute.SpatialAttributeInterpolator;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EnvironmentAttributeProbe.class)
abstract class BiomeSamplesMixin {
    @Shadow @Final private SpatialAttributeInterpolator biomeInterpolator;
    @Unique private BiomeSamples.Memory antimatter$memory;

    @Inject(method = "reset", at = @At("HEAD"))
    private void antimatter$forget(CallbackInfo ci) {
        if (antimatter$memory != null) antimatter$memory.forget();
    }

    /** The probe has already advanced the attribute values. Replace only its final biome sampling step. */
    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/attribute/SpatialAttributeInterpolator;clear()V"), cancellable = true)
    private void antimatter$sections(Level level, Vec3 position, CallbackInfo ci) {
        if (level instanceof ClientLevel && Feature.CLIENT_BIOMES.on()) {
            if (antimatter$memory == null) antimatter$memory = new BiomeSamples.Memory();
            if (BiomeSamples.sample(level, position, antimatter$memory, biomeInterpolator.weightsBySource)) {
                ci.cancel();
                return;
            }
        }
        if (antimatter$memory != null) antimatter$memory.forget();
    }
}
