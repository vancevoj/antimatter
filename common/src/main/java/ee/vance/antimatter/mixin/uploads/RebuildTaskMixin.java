package ee.vance.antimatter.mixin.uploads;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.chunks.UploadQueue;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import org.spongepowered.asm.mixin.Mixin;

import java.util.concurrent.CompletableFuture;

/** Opens an upload group around a section rebuild, so all its layers upload together. */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$RebuildTask")
abstract class RebuildTaskMixin {
    @WrapMethod(method = "doTask")
    private CompletableFuture<?> antimatter$group(SectionBufferBuilderPack pack, Operation<CompletableFuture<?>> original) {
        UploadQueue.Group g = UploadQueue.open(UploadQueue.urgent(this), this);
        try {
            return original.call(pack);
        } finally {
            UploadQueue.close(g);
        }
    }
}
