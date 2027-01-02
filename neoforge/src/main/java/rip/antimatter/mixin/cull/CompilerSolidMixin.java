package rip.antimatter.mixin.cull;

import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import rip.antimatter.modern.HiddenLand;
import rip.antimatter.modern.Solid;

import java.util.List;

/** Which blocks nobody can look through is written down with the mesh that shows them. */
@Mixin(SectionCompiler.class)
abstract class CompilerSolidMixin {
    @Shadow @Final private BlockRenderDispatcher blockRenderer;

    @Inject(method = "compile(Lnet/minecraft/core/SectionPos;Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;Ljava/util/List;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;", at = @At("RETURN"))
    private void antimatter$walls(SectionPos at, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers, List<?> more, CallbackInfoReturnable<SectionCompiler.Results> ci) {
        ci.getReturnValue().antimatter$solid = Solid.of(at, region, blockRenderer);
        ci.getReturnValue().antimatter$bounds = HiddenLand.bounds(ci.getReturnValue().renderedLayers);
    }
}
