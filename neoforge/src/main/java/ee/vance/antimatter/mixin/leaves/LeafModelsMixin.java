package ee.vance.antimatter.mixin.leaves;

import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.terrain.LeafCulling;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Which leaves are plain cubes, and whether one sees through them, is asked of the compiler that builds this section, not of what the game has by now. */
@Mixin(SectionCompiler.class)
abstract class LeafModelsMixin {
    @Shadow @Final private BlockStateModelSet blockModelSet;
    @Shadow @Final private boolean cutoutLeaves;

    @Inject(method = "compile(Lnet/minecraft/core/SectionPos;Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;Ljava/util/List;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;", at = @At("HEAD"))
    private void antimatter$models(CallbackInfoReturnable<SectionCompiler.Results> ci, @Local(argsOnly = true) RenderSectionRegion region) {
        LeafCulling.begin(region, blockModelSet, cutoutLeaves);
    }
}
