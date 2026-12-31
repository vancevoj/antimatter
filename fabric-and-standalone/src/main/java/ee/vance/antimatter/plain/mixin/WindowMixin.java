package ee.vance.antimatter.plain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Minecraft asks for OpenGL 3.2 and some drivers then give exactly that. Ask for the newest version first. */
@Mixin(Window.class)
abstract class WindowMixin {
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J", remap = false))
    private long antimatter$newest(int w, int h, CharSequence title, long monitor, long share, Operation<Long> original) {
        // Minecraft's own error handler would end the game at the first version the driver does not know.
        var handler = GLFW.glfwSetErrorCallback(null);
        long window = 0;
        try {
            for (int v : new int[]{46, 45, 44, 43, 42, 41, 40, 33}) {
                GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, v / 10);
                GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, v % 10);
                window = original.call(w, h, title, monitor, share);
                if (window != 0) break;
            }
        } finally {
            GLFW.glfwSetErrorCallback(handler);
        }
        if (window != 0) return window;
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
        return original.call(w, h, title, monitor, share);
    }
}
