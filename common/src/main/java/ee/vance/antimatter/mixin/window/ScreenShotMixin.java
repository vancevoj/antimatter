package ee.vance.antimatter.mixin.window;

import ee.vance.antimatter.loop.Direct;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.util.ScreenShotHelper;
import org.lwjgl.opengl.GL11;
import java.nio.IntBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(ScreenShotHelper.class)
abstract class ScreenShotMixin {
    @Redirect(method = "saveScreenshot(Ljava/io/File;Ljava/lang/String;IILnet/minecraft/client/shader/Framebuffer;)Lnet/minecraft/util/IChatComponent;", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glGetTexImage(IIIILjava/nio/IntBuffer;)V", remap = false))
    private static void am$read(int target, int level, int format, int type, IntBuffer pixels,
                                java.io.File dir, String name, int w, int h, Framebuffer f) {
        if (!Direct.readWindow(f, format, type, pixels)) GL11.glGetTexImage(target, level, format, type, pixels);
    }
}
