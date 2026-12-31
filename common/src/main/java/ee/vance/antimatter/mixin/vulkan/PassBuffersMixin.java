package ee.vance.antimatter.mixin.vulkan;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPass;
import com.mojang.renderpearl.util.TextureViewAndSampler;
import ee.vance.antimatter.modern.Barriers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every buffer and picture a pass can read is marked, so that later copies know whether they have to wait for it (Barriers). A call that Repeats leaves out was marked the first time. */
@Mixin(value = VulkanRenderPass.class, priority = 1500)
abstract class PassBuffersMixin {
    @Inject(method = "setUniform", at = @At("HEAD"))
    private void antimatter$value(int index, Object value, CallbackInfo ci) {
        if (value instanceof GpuBufferSlice s) Barriers.mark(s.buffer());
        else if (value instanceof TextureViewAndSampler t) Barriers.mark(t.view().texture());
    }

    @Inject(method = "setVertexBuffer", at = @At("HEAD"))
    private void antimatter$vertices(int slot, GpuBufferSlice buffer, CallbackInfo ci) {
        if (buffer != null) Barriers.mark(buffer.buffer());
    }

    @Inject(method = "setIndexBuffer", at = @At("HEAD"))
    private void antimatter$indices(GpuBuffer buffer, IndexType type, CallbackInfo ci) {
        Barriers.mark(buffer);
    }

    @Inject(method = {"drawIndexedIndirect", "drawIndirect"}, at = @At("HEAD"))
    private void antimatter$commands(GpuBufferSlice commands, int count, CallbackInfo ci) {
        Barriers.mark(commands.buffer());
    }
}
