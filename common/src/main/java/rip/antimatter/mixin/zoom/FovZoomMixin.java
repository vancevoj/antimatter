package rip.antimatter.mixin.zoom;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import rip.antimatter.client.Zoom;

/** The world's field of view. The hand has its own, which stays. */
@Mixin(GameRenderer.class)
abstract class FovZoomMixin {
    /** {@code world}: false for the hand. */
    @ModifyReturnValue(method = "getFov", at = @At("RETURN"))
    private float antimatter$zoom(float fov, Camera camera, float partialTick, boolean world) {
        return world ? (float) Zoom.fov(fov) : fov;
    }
}
