package rip.antimatter.mixin.distantland;

import com.llamalad7.mixinextras.sugar.Local;
import rip.antimatter.core.Feature;
import rip.antimatter.land.LandHooks;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The fog at the end of the real chunks moves to the end of the land. */
@Mixin(FogRenderer.class)
abstract class LandFogDataMixin {
    @Inject(method = "setupFog", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;getDevice()Lcom/mojang/blaze3d/systems/GpuDevice;"))
    private void antimatter$fog(Camera camera, int chunks, DeltaTracker time, float darken, ClientLevel level, CallbackInfoReturnable<Vector4f> ci, @Local FogData fog, @Local Vector4f colour) {
        if (Feature.DISTANT_LAND.on()) LandHooks.fog(fog, colour, chunks);
    }
}
