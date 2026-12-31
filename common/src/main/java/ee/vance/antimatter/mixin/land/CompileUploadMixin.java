package ee.vance.antimatter.mixin.land;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.MeshData;
import ee.vance.antimatter.modern.Uploads;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.nio.ByteBuffer;

/** A section with nothing to draw is shown at once by its builder: not over a newer result, and an older one does not come back. */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$CompileTask")
public abstract class CompileUploadMixin {
    @Shadow @Final private long startTimeNs;

    /** A layer its builder wrote to its place already comes without bytes. */
    @WrapOperation(method = "doTask", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/MeshData;vertexBuffer()Ljava/nio/ByteBuffer;"))
    private ByteBuffer antimatter$bytes(MeshData mesh, Operation<ByteBuffer> game) {
        return mesh.antimatter$place != null ? null : game.call(mesh);
    }

    @WrapOperation(method = "doTask", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;setSectionMesh(Lnet/minecraft/client/renderer/chunk/SectionMesh;)Lnet/minecraft/client/renderer/chunk/SectionMesh;"))
    private SectionMesh antimatter$empty(SectionRenderDispatcher.RenderSection section, SectionMesh mesh, Operation<SectionMesh> game) {
        if (Uploads.now == null) return game.call(section, mesh);
        synchronized (section) {
            return Uploads.emptied(section, startTimeNs) ? game.call(section, mesh) : CompiledSectionMesh.EMPTY;
        }
    }
}
