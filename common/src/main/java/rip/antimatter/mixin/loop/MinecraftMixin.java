package rip.antimatter.mixin.loop;

import rip.antimatter.core.Feature;
import rip.antimatter.loop.Pacer;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.Display;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    /** Twice a frame the game asks OpenGL for errors, and the graphics driver finishes all its work first. Only the start is still checked. */
    @Inject(method = "checkGLError", at = @At("HEAD"), cancellable = true)
    private void am$noCheck(String where, CallbackInfo ci) { if (Feature.ERRORS.on() && where.endsWith("render")) ci.cancel(); }

    @Redirect(method = "runGameLoop", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;sync(I)V", remap = false))
    private void am$pace(int fps) { if (Pacer.locked()) return; if (Feature.PACING.on()) Pacer.sync(fps); else Display.sync(fps); }
}
