package rip.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.MeshData;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.modern.FaceOrder;
import rip.antimatter.modern.Undersides;
import rip.antimatter.modern.WaterSheets;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Work only on the section compiler's finished buffers. Other uses of BufferBuilder are untouched. */
@Mixin(SectionCompiler.class)
abstract class FaceOrderMixin {
    @ModifyExpressionValue(method = "compile(Lnet/minecraft/core/SectionPos;Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;Ljava/util/List;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/BufferBuilder;build()Lcom/mojang/blaze3d/vertex/MeshData;"))
    private MeshData antimatter$group(MeshData mesh, @Local ChunkSectionLayer layer, @Local(argsOnly = true) SectionBufferBuilderPack buffers) {
        if (mesh == null || !Feature.TERRAIN.on()) return mesh;
        if (layer == ChunkSectionLayer.TRANSLUCENT && Feature.WATER_SHEETS.on()) {
            try {
                mesh = WaterSheets.join(mesh, layer, buffers.buffer(layer));
            } catch (RuntimeException e) {
                Guard.fail(Feature.WATER_SHEETS, e);
            }
        }
        if (!Feature.TERRAIN_FACE_SKIP.on()) return mesh;
        try {
            FaceOrder.sort(mesh, layer);
            if (layer == ChunkSectionLayer.TRANSLUCENT && mesh.antimatter$faces != null)
                mesh.antimatter$undersides = Undersides.of(mesh, layer);
        } catch (RuntimeException e) {
            Guard.fail(Feature.TERRAIN_FACE_SKIP, e);
        }
        return mesh;
    }
}
