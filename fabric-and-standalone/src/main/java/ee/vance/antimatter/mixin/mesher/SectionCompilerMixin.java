package ee.vance.antimatter.mixin.mesher;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.mesher.Mesher;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;

/** Every section compile (async and sync rebuilds) goes through the mesher, which calls vanilla's on any doubt. */
@Mixin(SectionCompiler.class)
abstract class SectionCompilerMixin {
    @WrapMethod(method = "compile(Lnet/minecraft/core/SectionPos;Lnet/minecraft/client/renderer/chunk/RenderChunkRegion;Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;")
    private SectionCompiler.Results antimatter$mesh(SectionPos pos, RenderChunkRegion region, VertexSorting sorting, SectionBufferBuilderPack pack, Operation<SectionCompiler.Results> four) {
        List<AddSectionGeometryEvent.AdditionalSectionRenderer> extra = List.of();
        Operation<SectionCompiler.Results> original = a -> four.call(a[0], a[1], a[2], a[3]);
        return Mesher.compile((SectionCompiler) (Object) this, pos, region, sorting, pack, extra, original);
    }
}
