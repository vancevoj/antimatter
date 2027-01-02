package rip.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import rip.antimatter.start.Start;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The pipelines of the game's loading screen are not made beforehand when our window shows the title already. Should the loading screen come after all, they are made when it asks. */
@Mixin(GameRenderer.class)
abstract class PreloadMixin {
    @WrapOperation(method = "preloadUiShader", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;getCompiledPipeline(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;"))
    private static CompiledRenderPipeline antimatter$onDemand(RenderPipeline pipeline, Operation<CompiledRenderPipeline> own) {
        return Start.on() ? null : own.call(pipeline);
    }
}
