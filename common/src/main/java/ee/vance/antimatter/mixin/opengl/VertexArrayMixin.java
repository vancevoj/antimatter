package ee.vance.antimatter.mixin.opengl;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.GlLean;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** A vertex array remembers its buffers; the same ones are not bound again. */
@Mixin(targets = "com.mojang.renderpearl.backend.opengl.VertexArray$Separate")
abstract class VertexArrayMixin {
    @Unique private final GlLean.Bound antimatter$bound = new GlLean.Bound();

    @WrapOperation(method = "bind", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/ARBVertexAttribBinding;glBindVertexBuffer(IIJI)V", ordinal = 1, remap = false))
    private void antimatter$once(int slot, int buffer, long offset, int stride, Operation<Void> original, @Local GpuBufferSlice slice) {
        if (!antimatter$bound.has(slot, slice) || !Feature.GL_LEAN.on()) original.call(slot, buffer, offset, stride);
    }
}
