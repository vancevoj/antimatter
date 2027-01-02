package rip.antimatter.mixin.zoom;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import rip.antimatter.client.Zoom;

@Mixin(GameRenderer.class)
abstract class FovZoomMixin {
    /** {@code world}: false for the hand. */
    @ModifyReturnValue(method = "getFov", at = @At("RETURN"))
    private double antimatter$zoom(double fov, Camera camera, float partialTick, boolean world) {
        return world ? Zoom.fov(fov) : fov;
    }
}
