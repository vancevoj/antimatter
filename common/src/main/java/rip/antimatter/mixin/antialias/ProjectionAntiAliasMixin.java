package rip.antimatter.mixin.antialias;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import rip.antimatter.scale.AntiAlias;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.PerspectiveProjectionMatrixBuffer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** render.antiAlias: the world of a frame is drawn moved by a part of a pixel. What is in view is decided without it. */
@Mixin(GameRenderer.class)
abstract class ProjectionAntiAliasMixin {
    @Shadow @Final private Minecraft minecraft;

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/client/renderer/PerspectiveProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"))
    private GpuBufferSlice antimatter$move(PerspectiveProjectionMatrixBuffer buffer, Matrix4f projection, Operation<GpuBufferSlice> original) {
        var window = minecraft.getWindow();
        Matrix4f still = new Matrix4f(projection);
        AntiAlias.project(projection, minecraft.getMainRenderTarget(), window.getWidth(), window.getHeight());
        GpuBufferSlice moved = original.call(buffer, projection);
        projection.set(still); // everything after it looks at the world as it is
        return moved;
    }
}
