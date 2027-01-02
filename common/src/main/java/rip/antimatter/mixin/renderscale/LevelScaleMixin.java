package rip.antimatter.mixin.renderscale;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import rip.antimatter.scale.RenderScale;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** render.scale: the world alone is drawn into a target of its own size; the hand and all that follows get the full one. */
@Mixin(GameRenderer.class)
abstract class LevelScaleMixin {
    @Shadow @Final private Minecraft minecraft;

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V"))
    private void antimatter$scaled(LevelRenderer level, GraphicsResourceAllocator pool, DeltaTracker time, boolean outline, Camera camera, Matrix4f turn, Matrix4f projection, Matrix4f culling, GpuBufferSlice fog, Vector4f colour, boolean sky, Operation<Void> original) {
        var window = minecraft.getWindow();
        if (!RenderScale.begin(minecraft.getMainRenderTarget(), window.getWidth(), window.getHeight())) {
            original.call(level, pool, time, outline, camera, turn, projection, culling, fog, colour, sky);
            return;
        }
        boolean drawn = false;
        try {
            original.call(level, pool, time, outline, camera, turn, projection, culling, fog, colour, sky);
            drawn = true;
        } finally {
            if (drawn) RenderScale.finish(false, camera, minecraft.level == null ? 0 : minecraft.level.getRainLevel(time.getGameTimeDeltaPartialTick(false)));
            else RenderScale.abort();
        }
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void antimatter$close(CallbackInfo ci) {
        RenderScale.close();
    }
}
