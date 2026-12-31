package ee.vance.antimatter.mixin.terrain;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import ee.vance.antimatter.terrain.Terrain;
import ee.vance.antimatter.terrain.TerrainBuffer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The last step of a section upload: the GL write goes to the section's region instead of its own buffer. */
@Mixin(VertexBuffer.class)
abstract class VertexBufferTerrainMixin implements TerrainBuffer {
    @Unique
    private SectionRenderDispatcher.RenderSection antimatter$owner;
    @Unique
    private int antimatter$layer;

    @Override
    public SectionRenderDispatcher.RenderSection antimatter$owner() {
        return antimatter$owner;
    }

    @Override
    public int antimatter$layer() {
        return antimatter$layer;
    }

    @Override
    public void antimatter$own(SectionRenderDispatcher.RenderSection owner, int layer) {
        antimatter$owner = owner;
        antimatter$layer = layer;
    }

    @Inject(method = "upload", at = @At("HEAD"), cancellable = true)
    private void antimatter$upload(MeshData meshData, CallbackInfo ci) {
        if (antimatter$owner != null && Terrain.ownsUploads(antimatter$layer)
                && Terrain.upload((VertexBuffer) (Object) this, antimatter$owner, antimatter$layer, meshData)) {
            ci.cancel();
        }
    }

    @Inject(method = "uploadIndexBuffer", at = @At("HEAD"), cancellable = true)
    private void antimatter$uploadIndices(ByteBufferBuilder.Result result, CallbackInfo ci) {
        if (antimatter$owner != null && Terrain.ownsUploads(antimatter$layer)) {
            ci.cancel();
            Terrain.uploadSorted((VertexBuffer) (Object) this, antimatter$owner, antimatter$layer, result);
        }
    }
}
