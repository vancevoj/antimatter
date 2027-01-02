package rip.antimatter.mixin.renderscale;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import rip.antimatter.scale.RenderScale;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** render.scale: the world alone is drawn into a target of its own size; the hand and all that follows get the full one. */
@Mixin(GameRenderer.class)
abstract class LevelScaleMixin {
    @Shadow @Final private RenderTarget mainRenderTarget;

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lorg/joml/Vector4f;ZZ)V"))
    private void antimatter$scaled(LevelRenderer level, GraphicsResourceAllocator pool, boolean outline, CameraRenderState camera, GpuBufferSlice fog, org.joml.Vector4f colour, boolean sky, boolean depth, Operation<Void> original) {
        var window = ((GameRenderer) (Object) this).gameRenderState().windowRenderState;
        if (!RenderScale.begin(mainRenderTarget, camera, window.width, window.height)) {
            original.call(level, pool, outline, camera, fog, colour, sky, depth);
            return;
        }
        boolean drawn = false;
        try {
            original.call(level, pool, outline, camera, fog, colour, sky, depth);
            drawn = true;
        } finally {
            if (drawn) RenderScale.finish(depth, camera, ((GameRenderer) (Object) this).gameRenderState().levelRenderState.weatherRenderState.intensity);
            else RenderScale.abort();
        }
    }

    @ModifyReturnValue(method = "mainRenderTarget", at = @At("RETURN"))
    private RenderTarget antimatter$world(RenderTarget main) {
        return RenderScale.main(main);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void antimatter$close(CallbackInfo ci) {
        RenderScale.close();
    }
}
