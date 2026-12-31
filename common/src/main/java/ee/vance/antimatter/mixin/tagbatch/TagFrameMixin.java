package ee.vance.antimatter.mixin.tagbatch;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.fx.TagBatch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No run outlives its frame. */
@Mixin(RenderSystem.class)
public abstract class TagFrameMixin {
    @Inject(method = "flipFrame", at = @At("HEAD"))
    private static void antimatter$tagFrame(CallbackInfo ci) {
        TagBatch.barrier("frame end");
    }
}
