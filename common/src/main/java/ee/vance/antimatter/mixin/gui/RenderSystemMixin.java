package ee.vance.antimatter.mixin.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.gui.IconAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Frame end for the atlas: last flush, readback fences, finished pixel proofs. */
@Mixin(RenderSystem.class)
public abstract class RenderSystemMixin {
    @Inject(method = "flipFrame", at = @At("HEAD"))
    private static void antimatter$frameEnd(long window, CallbackInfo ci) {
        IconAtlas.endFrame();
    }
}
