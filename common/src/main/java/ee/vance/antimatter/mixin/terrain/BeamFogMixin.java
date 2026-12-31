package ee.vance.antimatter.mixin.terrain;

import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.modern.Fog;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Beams of beacons and end gateways show through fog that hides the land around them. */
@Mixin(BeaconRenderer.class)
abstract class BeamFogMixin {
    @Inject(method = "submitBeaconBeam(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/resources/Identifier;FFIIIFF)V", at = @At("HEAD"))
    private static void antimatter$beam(PoseStack pose, SubmitNodeCollector nodes, Identifier texture, float scale, float time, int start, int height, int color, float inner, float outer, CallbackInfo ci) {
        Fog.beam();
    }
}
