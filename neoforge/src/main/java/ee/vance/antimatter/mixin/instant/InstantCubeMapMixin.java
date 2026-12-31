package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.boot.InstantHome;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.CubeMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks the panorama's draws and the angles they used. */
@Mixin(CubeMap.class)
public abstract class InstantCubeMapMixin {
    /** Offscreen recording passes all use one angle, so they can be compared pixel for pixel. */
    @ModifyVariable(method = "render", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private float antimatter$pinnedYaw(float yaw) {
        return InstantHome.pinYaw(yaw);
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void antimatter$start(Minecraft mc, float pitch, float yaw, float alpha, CallbackInfo ci) {
        InstantHome.panoramaStart(pitch, yaw, alpha);
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void antimatter$end(Minecraft mc, float pitch, float yaw, float alpha, CallbackInfo ci) {
        InstantHome.panoramaEnd();
    }
}
