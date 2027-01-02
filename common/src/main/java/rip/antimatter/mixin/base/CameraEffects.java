package rip.antimatter.mixin.base;

import rip.antimatter.visual.Effects;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(EntityRenderer.class)
abstract class CameraEffects {
    @Shadow private float fovModifierHand;
    @Shadow private float fovModifierHandPrev;

    @Redirect(method = "getFOVModifier", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/EntityRenderer;fovModifierHand:F"))
    private float am$fov(EntityRenderer renderer) { return Effects.fov(fovModifierHand); }

    @Redirect(method = "getFOVModifier", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/EntityRenderer;fovModifierHandPrev:F"))
    private float am$oldFov(EntityRenderer renderer) { return Effects.fov(fovModifierHandPrev); }

    @Redirect(method = "setupCameraTransform", at = @At(value = "FIELD", target = "Lnet/minecraft/client/entity/EntityPlayerSP;timeInPortal:F"))
    private float am$distortion(EntityPlayerSP player) { return Effects.portal(player.timeInPortal); }

    @Redirect(method = "setupCameraTransform", at = @At(value = "FIELD", target = "Lnet/minecraft/client/entity/EntityPlayerSP;prevTimeInPortal:F"))
    private float am$previous(EntityPlayerSP player) { return Effects.portal(player.prevTimeInPortal); }
}
