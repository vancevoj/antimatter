package ee.vance.antimatter.mixin.rendercore;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.rendercore.Frames;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The swap ends the render core's frame: its arena segment is fenced here. */
@Mixin(value = RenderSystem.class, remap = false)
public abstract class FrameCoreMixin {
    @Inject(method = "flipFrame", at = @At("HEAD"))
    private static void antimatter$endFrame(long window, CallbackInfo ci) {
        Frames.endFrame();
    }
}
