package ee.vance.antimatter.mixin.distantland;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.land.LandHooks;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The fog at the end of the real chunks moves to the end of the land. */
@Mixin(FogRenderer.class)
abstract class LandFogDataMixin {
    @Inject(method = "setupFog", at = @At("RETURN"), require = 0)
    private void antimatter$fog(Camera camera, int chunks, DeltaTracker time, float darken, ClientLevel level, boolean boss, CallbackInfoReturnable<FogData> ci) {
        if (Feature.DISTANT_LAND.on()) LandHooks.fog(ci.getReturnValue(), chunks);
    }
}
