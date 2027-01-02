package rip.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import rip.antimatter.modern.SkyLast;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;

/** Use the existing depth attachment without closing the main pass below its owner. */
@Mixin(SkyRenderer.class)
abstract class SkyPassMixin {
    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/renderpearl/api/commands/RenderPass;"))
    private RenderPass antimatter$main(CommandEncoder encoder, Supplier<String> label, GpuTextureView color, Optional<?> clear,
                                       GpuTextureView depth, OptionalDouble clearDepth, Operation<RenderPass> original) {
        return SkyLast.main == null ? original.call(encoder, label, color, clear, depth, clearDepth) : SkyLast.main;
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/RenderPass;close()V"))
    private void antimatter$end(RenderPass pass, Operation<Void> original) {
        if (pass != SkyLast.main) original.call(pass);
    }

    @ModifyArg(method = {"renderSkyDisc", "renderDarkDisc", "drawCelestialBody", "renderStars", "renderSunriseAndSunset", "renderEndSky"},
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;getCompiledPipeline(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;"), index = 0)
    private RenderPipeline antimatter$far(RenderPipeline pipeline) {
        return SkyLast.pipeline(pipeline);
    }
}
