package ee.vance.antimatter.mixin.window;

import ee.vance.antimatter.loop.Direct;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.client.renderer.GlStateManager;
import java.nio.IntBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(ScreenShotHelper.class)
abstract class ScreenShotMixin {
    @Redirect(method = "createScreenshot", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;glGetTexImage(IIIILjava/nio/IntBuffer;)V"))
    private static void am$read(int target, int level, int format, int type, IntBuffer pixels,
                                int w, int h, Framebuffer f) {
        if (!Direct.readWindow(f, format, type, pixels)) GlStateManager.glGetTexImage(target, level, format, type, pixels);
    }
}
