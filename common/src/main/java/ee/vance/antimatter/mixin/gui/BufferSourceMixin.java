package ee.vance.antimatter.mixin.gui;

import ee.vance.antimatter.gui.IconAtlas;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Queued icons draw before any batched GUI draw (text, fills, other items), so their order matches vanilla. */
@Mixin(MultiBufferSource.BufferSource.class)
public abstract class BufferSourceMixin {
    @Inject(method = "endBatch()V", at = @At("HEAD"))
    private void antimatter$endAll(CallbackInfo ci) {
        IconAtlas.safeFlush(false);
    }

    @Inject(method = "endBatch(Lnet/minecraft/client/renderer/RenderType;)V", at = @At("HEAD"))
    private void antimatter$endOne(RenderType type, CallbackInfo ci) {
        IconAtlas.safeFlush(false);
    }

    @Inject(method = "endLastBatch", at = @At("HEAD"))
    private void antimatter$endLast(CallbackInfo ci) {
        IconAtlas.safeFlush(false);
    }
}
