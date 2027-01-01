package ee.vance.antimatter.mixin.window;

import ee.vance.antimatter.loop.Direct;
import net.minecraft.client.Minecraft;
import net.minecraft.client.shader.Framebuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Redirect(method = "runGameLoop", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/shader/Framebuffer;bindFramebuffer(Z)V"))
    private void am$begin(Framebuffer f, boolean view) { Direct.begin(f); }

    @Redirect(method = "runGameLoop", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/shader/Framebuffer;framebufferRender(II)V"))
    private void am$end(Framebuffer f, int w, int h) { Direct.end(f, w, h); }
}
