package rip.antimatter.mixin.antialias;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import rip.antimatter.scale.AntiAlias;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** render.antiAlias: the world of a frame is drawn moved by a part of a pixel. What is in view is decided without it. */
@Mixin(GameRenderer.class)
abstract class ProjectionAntiAliasMixin {
    @Shadow @Final private RenderTarget mainRenderTarget;

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"))
    private GpuBufferSlice antimatter$move(ProjectionMatrixBuffer buffer, Matrix4f projection, Operation<GpuBufferSlice> original) {
        var state = ((GameRenderer) (Object) this).gameRenderState();
        AntiAlias.project(projection, mainRenderTarget, state.levelRenderState.cameraRenderState, state.windowRenderState.width, state.windowRenderState.height);
        return original.call(buffer, projection);
    }
}
