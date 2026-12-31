package ee.vance.antimatter.mixin.uploads;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexBuffer;
import ee.vance.antimatter.chunks.UploadQueue;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;

@Mixin(SectionRenderDispatcher.class)
abstract class SectionRenderDispatcherMixin {
    /** The upload queue becomes the grouping queue (same interface, vanilla meaning for vanilla calls). */
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/google/common/collect/Queues;newConcurrentLinkedQueue()Ljava/util/concurrent/ConcurrentLinkedQueue;", remap = false))
    private ConcurrentLinkedQueue<?> antimatter$queue(Operation<ConcurrentLinkedQueue<?>> original) {
        return Feature.UPLOAD_BUDGET.on() ? new UploadQueue() : original.call();
    }

    @Inject(method = "uploadSectionLayer", at = @At("HEAD"))
    private void antimatter$layer(com.mojang.blaze3d.vertex.MeshData meshData, VertexBuffer vertexBuffer, CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        UploadQueue.noteBuffer(vertexBuffer);
    }

    @Inject(method = "uploadSectionIndexBuffer", at = @At("HEAD"))
    private void antimatter$index(com.mojang.blaze3d.vertex.ByteBufferBuilder.Result result, VertexBuffer vertexBuffer, CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        UploadQueue.noteBuffer(vertexBuffer);
    }
}
