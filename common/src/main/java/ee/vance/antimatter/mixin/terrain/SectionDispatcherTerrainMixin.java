package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import ee.vance.antimatter.terrain.Terrain;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/** Worker side: repack and stamp each mesh while still on the thread that built it. */
@Mixin(SectionRenderDispatcher.class)
abstract class SectionDispatcherTerrainMixin {
    /** Builder cap (terrain.builders): no new build while the cap is in flight; vanilla calls runTask again when one ends. */
    @Inject(method = "runTask", at = @At("HEAD"), cancellable = true)
    private void antimatter$cap(CallbackInfo ci) {
        if (ee.vance.antimatter.terrain.Builders.hold(((SectionRenderDispatcher) (Object) this).getFreeBufferCount())) {
            ci.cancel();
        }
    }

    @Inject(method = "uploadSectionLayer", at = @At("HEAD"))
    private void antimatter$prepare(MeshData meshData, VertexBuffer vertexBuffer, CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        Terrain.prepareOnWorker(meshData, vertexBuffer);
    }

    // Only omit the temporary VAO bind inside the dispatcher. The original upload,
    // invalid buffer handling and final unbind still run at their usual sites.
    @WrapWithCondition(method = "lambda$uploadSectionLayer$5", require = 0,
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexBuffer;bind()V"))
    private static boolean antimatter$bindMesh(VertexBuffer buffer, @Local(argsOnly = true) MeshData mesh) {
        MeshData.DrawState ds = mesh.drawState();
        return ds.format() != DefaultVertexFormat.BLOCK || ds.mode() != VertexFormat.Mode.QUADS
                || !Terrain.skipUploadBind(buffer);
    }

    @WrapWithCondition(method = "lambda$uploadSectionIndexBuffer$6", require = 0,
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexBuffer;bind()V"))
    private static boolean antimatter$bindIndices(VertexBuffer buffer) {
        return !Terrain.skipUploadBind(buffer);
    }
}
