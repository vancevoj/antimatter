package ee.vance.antimatter.mixin.cull;

import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.modern.Solid;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidStateModelSet;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Whoever builds a section also writes down which of its blocks are walls (see {@link Solid}). */
@Mixin(SectionCompiler.class)
abstract class CompilerSolidMixin {
    @Shadow @Final private BlockStateModelSet blockModelSet;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$models(boolean ao, boolean cutoutLeaves, BlockStateModelSet blocks, FluidStateModelSet fluids, BlockColors colors, CallbackInfo ci) {
        Solid.models(blocks);
    }

    @Inject(method = "compile(Lnet/minecraft/core/SectionPos;Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;Ljava/util/List;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;", at = @At("RETURN"))
    private void antimatter$walls(SectionPos at, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers, java.util.List<?> more, CallbackInfoReturnable<SectionCompiler.Results> ci) {
        ci.getReturnValue().antimatter$solid = Solid.of(at, region, blockModelSet);
    }
}
