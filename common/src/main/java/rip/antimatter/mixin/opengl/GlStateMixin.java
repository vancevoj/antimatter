package rip.antimatter.mixin.opengl;

import com.mojang.renderpearl.backend.opengl.GlStateManager;
import rip.antimatter.core.Feature;
import org.lwjgl.opengl.GL33C;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A framebuffer for reading and drawing is bound once, not once for each: the driver does all its work both times. */
@Mixin(GlStateManager.class)
abstract class GlStateMixin {
    @Shadow private static int readFbo;
    @Shadow private static int writeFbo;

    @Inject(method = "_glBindFramebuffer", at = @At("HEAD"), cancellable = true)
    private static void antimatter$both(int target, int id, CallbackInfo ci) {
        if (target != GL33C.GL_FRAMEBUFFER || readFbo == id || writeFbo == id || !Feature.GL_LEAN.on()) return;
        GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, id);
        readFbo = writeFbo = id;
        ci.cancel();
    }
}
