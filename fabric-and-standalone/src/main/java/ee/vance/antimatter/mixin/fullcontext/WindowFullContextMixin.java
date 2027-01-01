package ee.vance.antimatter.mixin.fullcontext;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import ee.vance.antimatter.client.FullContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game window's context request (see {@link FullContext}). */
@Mixin(Window.class)
public abstract class WindowFullContextMixin {
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwWindowHint(II)V"))
    private void antimatter$hint(int hint, int value, Operation<Void> original) {
        FullContext.hint(hint, value);
        original.call(hint, value);
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J"))
    private long antimatter$window(int width, int height, CharSequence title, long monitor, long share, Operation<Long> original) {
        return FullContext.create(() -> original.call(width, height, title, monitor, share));
    }
}
