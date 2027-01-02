package rip.antimatter.mixin.distantland;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import rip.antimatter.core.Feature;
import rip.antimatter.land.LandHooks;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** From where the world of this frame is seen. */
@Mixin(LevelRenderer.class)
abstract class LandLevelRendererMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void antimatter$from(GraphicsResourceAllocator pool, DeltaTracker time, boolean outline, Camera camera, Matrix4f turn, Matrix4f projection, Matrix4f culling, GpuBufferSlice fog, Vector4f colour, boolean sky, CallbackInfo ci) {
        if (Feature.DISTANT_LAND.on()) LandHooks.from(camera, turn, projection);
    }
}
