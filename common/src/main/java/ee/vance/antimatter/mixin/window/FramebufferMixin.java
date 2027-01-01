package ee.vance.antimatter.mixin.window;

import ee.vance.antimatter.loop.Direct;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.Framebuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(Framebuffer.class)
abstract class FramebufferMixin {
    @Redirect(method = "bindFramebuffer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/OpenGlHelper;glBindFramebuffer(II)V"))
    private void am$window(int target, int id) { OpenGlHelper.glBindFramebuffer(target, Direct.isWindow((Framebuffer) (Object) this) ? 0 : id); }
}
