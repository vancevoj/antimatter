package rip.antimatter.mixin.base;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rip.antimatter.client.Zoom;

/** The view, the hands and the slow camera while zooming. */
@Mixin(EntityRenderer.class)
abstract class ZoomCamera {
    @Inject(method = "updateCameraAndRender", at = @At("HEAD"))
    private void am$zoomFrame(CallbackInfo ci) {
        Zoom.frame(Minecraft.getMinecraft());
    }

    /** {@code world}: false for the hand. */
    @ModifyReturnValue(method = "getFOVModifier", at = @At("RETURN"))
    private float am$zoom(float fov, float partial, boolean world) {
        return world ? Zoom.fov(fov) : fov;
    }

    @Inject(method = "renderHand", at = @At("HEAD"), cancellable = true)
    private void am$noHands(CallbackInfo ci) {
        if (Zoom.hidesHands()) ci.cancel();
    }

    @ModifyExpressionValue(method = {"updateCameraAndRender", "updateRenderer"}, at = @At(value = "FIELD", target = "Lnet/minecraft/client/settings/GameSettings;smoothCamera:Z", opcode = Opcodes.GETFIELD))
    private boolean am$zoomCamera(boolean game) {
        return game || Zoom.slowCamera();
    }
}
