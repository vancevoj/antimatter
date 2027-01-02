package rip.antimatter.mixin.zoom;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import rip.antimatter.client.Zoom;

/** The world's field of view. The hand has its own, which stays. */
@Mixin(Camera.class)
abstract class FovZoomMixin {
    @ModifyReturnValue(method = "calculateFov", at = @At("RETURN"))
    private float antimatter$zoom(float fov) {
        return (float) Zoom.fov(fov);
    }
}
