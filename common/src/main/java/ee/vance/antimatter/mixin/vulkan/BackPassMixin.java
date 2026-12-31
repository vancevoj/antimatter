package ee.vance.antimatter.mixin.vulkan;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPass;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPipeline;
import ee.vance.antimatter.modern.Repeats;
import it.unimi.dsi.fastutil.objects.ReferenceList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Values, buffers and whole sets of bindings that are bound already are not bound again within a pass (Repeats). */
@Mixin(VulkanRenderPass.class)
abstract class BackPassMixin {
    @Shadow protected VulkanRenderPipeline pipeline;
    @Shadow private boolean anyDescriptorDirty;
    @Shadow @Final protected ReferenceList<Object> uniforms;

    /** What the bound set holds, by binding, and which layout it was made for (0: none is bound). */
    @Unique private Object[] antimatter$bound;
    @Unique private int antimatter$layout;
    @Unique private GpuBufferSlice antimatter$vertices;
    @Unique private GpuBuffer antimatter$indices;
    @Unique private IndexType antimatter$indexType;

    @Inject(method = "setUniform", at = @At("HEAD"), cancellable = true)
    private void antimatter$value(int index, Object value, CallbackInfo ci) {
        if (value == null || !Repeats.on()) return;
        Object old = uniforms.get(index);
        if (value == old || value.equals(old)) ci.cancel();
    }

    @Inject(method = "setVertexBuffer", at = @At("HEAD"), cancellable = true)
    private void antimatter$vertices(int slot, GpuBufferSlice buffer, CallbackInfo ci) {
        if (slot != 0 || buffer == null) return;
        if (buffer.equals(antimatter$vertices) && Repeats.on()) {
            Repeats.buffers++;
            ci.cancel();
        }
        antimatter$vertices = buffer;
    }

    @Inject(method = "setIndexBuffer", at = @At("HEAD"), cancellable = true)
    private void antimatter$indices(GpuBuffer buffer, IndexType type, CallbackInfo ci) {
        if (buffer == antimatter$indices && type == antimatter$indexType && Repeats.on()) {
            Repeats.buffers++;
            ci.cancel();
        }
        antimatter$indices = buffer;
        antimatter$indexType = type;
    }

    @Inject(method = "pushDescriptors", at = @At("HEAD"), cancellable = true)
    private void antimatter$set(CallbackInfo ci) {
        if (!anyDescriptorDirty || pipeline == null || !Repeats.on()) return;
        Repeats.asked++;
        int layout = ((Repeats.Layout) (Object) pipeline).antimatter$layout();
        List<CompiledRenderPipeline.CreateInfo.Uniform> wanted = pipeline.uniforms();
        int n = uniforms.size();
        Object[] bound = antimatter$bound;
        if (layout != 0 && layout == antimatter$layout) {
            boolean same = true;
            for (int i = 0, m = wanted.size(); i < m && same; i++) {
                int at = wanted.get(i).binding();
                Object value = uniforms.get(at);
                same = value != null && value.equals(bound[at]);
            }
            if (same) {
                anyDescriptorDirty = false;
                Repeats.sets++;
                ci.cancel();
                return;
            }
        }
        if (bound == null || bound.length < n) bound = antimatter$bound = new Object[Math.max(n, 16)];
        for (int i = 0; i < n; i++) bound[i] = uniforms.get(i);
        antimatter$layout = layout;
    }
}
