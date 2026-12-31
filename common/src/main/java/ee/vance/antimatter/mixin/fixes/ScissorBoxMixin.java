package ee.vance.antimatter.mixin.fixes;

import com.mojang.blaze3d.platform.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * In a window only a few pixels wide or tall, menu lists ask for a scissor box with a negative width or height, which
 * OpenGL rejects with GL_INVALID_VALUE on every frame (Mesa reports each one). An empty box shows the same nothing.
 */
@Mixin(GlStateManager.class)
abstract class ScissorBoxMixin {
    @ModifyArg(method = "_scissorBox", require = 0, index = 2, remap = false,
            at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL20;glScissor(IIII)V", remap = false))
    private static int antimatter$scissorWidth(int width) {
        return Math.max(0, width);
    }

    @ModifyArg(method = "_scissorBox", require = 0, index = 3, remap = false,
            at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL20;glScissor(IIII)V", remap = false))
    private static int antimatter$scissorHeight(int height) {
        return Math.max(0, height);
    }
}
