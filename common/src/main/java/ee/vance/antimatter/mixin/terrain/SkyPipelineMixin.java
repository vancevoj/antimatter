package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import ee.vance.antimatter.modern.SkyLast;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The sky's pipelines look at the depth: only where nothing stands. Drawn first, as in the game, that is everywhere. */
@Mixin(RenderPipelines.class)
abstract class SkyPipelineMixin {
    @WrapOperation(method = "lambda$sky$0", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/pipeline/RenderPipeline$Builder;build()Lcom/mojang/blaze3d/pipeline/RenderPipeline;"))
    private static RenderPipeline antimatter$far(RenderPipeline.Builder b, Operation<RenderPipeline> original) {
        return original.call(b.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false)).withShaderDefine(SkyLast.FAR));
    }
}
