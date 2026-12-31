package ee.vance.antimatter.mixin.batch;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.batch.Batcher;
import ee.vance.antimatter.batch.DrawStats;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Frame end: nothing stays pending; the next frame's on/off is decided here. */
@Mixin(RenderSystem.class)
public abstract class BatchFrameMixin {
    @Inject(method = "flipFrame", at = @At("HEAD"))
    private static void antimatter$frameEnd(long window, CallbackInfo ci) {
        if (RenderSystem.isOnRenderThread()) {
            Batcher.endFrame();
            DrawStats.endFrame();
        }
    }
}
