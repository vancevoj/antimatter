package ee.vance.antimatter.mixin.distantland;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.land.Land;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The view reaches to the end of the land. */
@Mixin(Camera.class)
abstract class LandCameraMixin {
    @ModifyExpressionValue(method = "update", at = @At(value = "INVOKE", ordinal = 0, target = "Ljava/lang/Math;max(FF)F"), require = 0)
    private float antimatter$far(float far) {
        return Land.farPlane(far);
    }
}
