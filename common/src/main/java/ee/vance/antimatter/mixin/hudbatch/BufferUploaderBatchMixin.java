package ee.vance.antimatter.mixin.hudbatch;

import com.mojang.blaze3d.vertex.BufferUploader;
import ee.vance.antimatter.hud.SpriteBatch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Any other immediate draw: the queued sprites first, before that draw uploads or binds anything. */
@Mixin(value = BufferUploader.class, remap = false)
public abstract class BufferUploaderBatchMixin {
    @Inject(method = {"drawWithShader", "draw"}, at = @At("HEAD"))
    private static void antimatter$otherDraw(CallbackInfo ci) {
        SpriteBatch.flush();
    }
}
