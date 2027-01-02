package rip.antimatter.mixin.mesher;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexSorting;
import rip.antimatter.modern.Cube;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;

/** terrain.mesher: a section is built with its blocks and their light in arrays (see {@link Cube}). */
@Mixin(SectionCompiler.class)
abstract class CompilerCubeMixin {
    @WrapMethod(method = "compile(Lnet/minecraft/core/SectionPos;Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;Ljava/util/List;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;")
    private SectionCompiler.Results antimatter$cube(SectionPos at, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers, java.util.List<?> extra, Operation<SectionCompiler.Results> game) {
        return Cube.with(at, region, () -> game.call(at, region, sorting, buffers, extra));
    }
}
