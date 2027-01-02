package rip.antimatter.mixin.uploads;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import rip.antimatter.chunks.UploadBudget;
import rip.antimatter.chunks.UploadQueue;
import rip.antimatter.frame.FrameTimeline;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
abstract class LevelRendererUploadMixin {
    @WrapOperation(method = "compileSections", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher;uploadAllPendingUploads()V"))
    private void antimatter$upload(SectionRenderDispatcher dispatcher, Operation<Void> original) {
        Object q = ((SectionRenderDispatcherAccessor) dispatcher).antimatter$toUpload();
        if (q instanceof UploadQueue uq && UploadBudget.drain(uq, dispatcher.getFreeBufferCount(), FrameTimeline.frameIndex())) {
            return;
        }
        original.call(dispatcher);
    }
}
