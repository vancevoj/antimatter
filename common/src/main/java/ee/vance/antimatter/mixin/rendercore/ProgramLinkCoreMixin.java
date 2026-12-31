package ee.vance.antimatter.mixin.rendercore;

import com.mojang.blaze3d.platform.GlStateManager;
import ee.vance.antimatter.rendercore.FastShader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A program linked or deleted through vanilla's wrapper: its uniforms start over, so the core forgets what it sent. */
@Mixin(value = GlStateManager.class, remap = false)
public abstract class ProgramLinkCoreMixin {
    @Inject(method = {"glLinkProgram", "glDeleteProgram"}, at = @At("HEAD"))
    private static void antimatter$link(int program, CallbackInfo ci) {
        FastShader.forgetPrograms();
    }
}
