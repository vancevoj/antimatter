package ee.vance.antimatter.mixin.distantland;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.land.LandHooks;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The fog at the end of the real chunks moves to the end of the land. */
@Mixin(FogRenderer.class)
abstract class LandFogMixin {
    @Inject(method = "setupFog", at = @At("RETURN"), require = 0)
    private static void antimatter$fog(Camera camera, FogRenderer.FogMode mode, float distance, boolean thick, float partial, CallbackInfo ci) {
        if (Feature.DISTANT_LAND.on()) LandHooks.fog(camera, mode, distance);
    }
}
