package rip.antimatter.mixin.vulkan;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import rip.antimatter.api.ShaderBridge;
import rip.antimatter.core.Feature;
import rip.antimatter.modern.Barriers;
import rip.antimatter.modern.Backend;
import rip.antimatter.modern.Uploads;
import org.joml.Vector4fc;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.ByteBuffer;

/**
 * Vulkan: the game stops the whole graphics card after every single copy, also between hundreds of copies that have
 * nothing to do with each other (new terrain, changed settings of a pass). Here the stop is remembered and made once,
 * right before the first command that could notice it.
 */
@Mixin(VulkanCommandEncoder.class)
public abstract class BarrierMixin implements Backend.Encoder, Uploads.Encoder {
    @Shadow private VkCommandBuffer currentCommandBuffer;

    @Shadow
    private VkCommandBuffer commandBuffer() {
        throw new AssertionError();
    }

    @Unique private final Barriers antimatter$b = new Barriers();
    @Unique private RenderPassDescriptor antimatter$pass;

    @Override
    public VkCommandBuffer antimatter$commands() {
        antimatter$stop(antimatter$b.own());
        return commandBuffer();
    }

    @Override
    public void antimatter$copied() {
        antimatter$b.after();
    }

    @Override
    public RenderPassDescriptor antimatter$pass() {
        return antimatter$pass;
    }

    @Unique
    private void antimatter$stop(boolean first) {
        if (first) try (MemoryStack stack = MemoryStack.stackPush()) {
            VulkanCommandEncoder.memoryBarrier(commandBuffer(), stack);
        }
    }

    /** Switched off, and no stop of ours is left to make: the game does it all. */
    @Unique
    private boolean antimatter$off() {
        return antimatter$b.off(Feature.GPU_STOPS.on());
    }

    @Inject(method = "memoryBarrier(Lorg/lwjgl/system/MemoryStack;)V", at = @At("HEAD"), cancellable = true)
    private void antimatter$remember(MemoryStack stack, CallbackInfo ci) {
        if (antimatter$off()) return;
        antimatter$b.after();
        ci.cancel();
    }

    @Inject(method = "writeToBuffer", at = @At("HEAD"))
    private void antimatter$write(GpuBufferSlice to, ByteBuffer data, CallbackInfo ci) {
        if (!antimatter$off()) antimatter$stop(antimatter$b.copy(null, 0, 0, to.buffer(), to.offset(), data.remaining()));
    }

    @Inject(method = "copyToBuffer", at = @At("HEAD"))
    private void antimatter$copy(GpuBufferSlice from, GpuBufferSlice to, CallbackInfo ci) {
        if (!antimatter$off()) antimatter$stop(antimatter$b.copy(from.buffer(), from.offset(), from.length(), to.buffer(), to.offset(), from.length()));
    }

    @Inject(method = "createRenderPass", at = @At("HEAD"))
    private void antimatter$begin(RenderPassDescriptor descriptor, CallbackInfoReturnable<RenderPassBackend> ci) {
        antimatter$pass = descriptor;
        antimatter$stop(antimatter$b.pass());
        for (var a : descriptor.colorAttachments()) if (a != null) Barriers.mark(a.textureView().texture());
        if (descriptor.depthAttachment() != null) Barriers.mark(descriptor.depthAttachment().textureView().texture());
    }

    /** Shader packs bind buffers of their own that nobody marks. */
    @Inject(method = "submitRenderPass", at = @At("HEAD"))
    private void antimatter$over(CallbackInfo ci) {
        antimatter$b.over(ShaderBridge.packActive());
    }

    // ---- pictures

    @Unique
    private void antimatter$picture(GpuTexture a, GpuTexture b) {
        if (!antimatter$off()) antimatter$stop(antimatter$b.picture(a, b));
    }

    @Inject(method = "clearColorTexture", at = @At("HEAD"))
    private void antimatter$clear(GpuTexture color, Vector4fc value, CallbackInfo ci) {
        antimatter$picture(color, null);
    }

    @Inject(method = "clearColorAndDepthTextures", at = @At("HEAD"))
    private void antimatter$clear(GpuTexture color, Vector4fc value, GpuTexture depth, double far, CallbackInfo ci) {
        antimatter$picture(color, depth);
    }

    @Inject(method = "clearDepthTexture", at = @At("HEAD"))
    private void antimatter$clear(GpuTexture depth, double far, CallbackInfo ci) {
        antimatter$picture(depth, null);
    }

    @Inject(method = "clearStencilTexture", at = @At("HEAD"))
    private void antimatter$clear(GpuTexture stencil, byte value, CallbackInfo ci) {
        antimatter$picture(stencil, null);
    }

    @Inject(method = "writeToTexture", at = @At("HEAD"))
    private void antimatter$write(GpuTexture to, ByteBuffer data, int level, int layer, int x, int y, int w, int h, CallbackInfo ci) {
        antimatter$picture(to, null);
    }

    @Inject(method = "copyTextureToTexture", at = @At("HEAD"))
    private void antimatter$copy(GpuTexture from, GpuTexture to, int level, int x, int y, int fromX, int fromY, int w, int h, CallbackInfo ci) {
        antimatter$picture(from, to);
    }

    // ---- the rest

    @Inject(method = {"copyBufferToTexture", "copyTextureToBuffer"}, at = @At("HEAD"))
    private void antimatter$other(CallbackInfo ci) {
        antimatter$stop(antimatter$b.other());
    }

    @Inject(method = "endCommandBuffer", at = @At("HEAD"))
    private void antimatter$end(CallbackInfo ci) {
        if (currentCommandBuffer != null) antimatter$stop(antimatter$b.other());
    }
}
