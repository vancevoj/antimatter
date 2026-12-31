package ee.vance.antimatter.mixin.opengl;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.backend.opengl.BufferStorage;
import com.mojang.renderpearl.backend.opengl.DirectStateAccess;
import com.mojang.renderpearl.backend.opengl.GlBuffer;
import com.mojang.renderpearl.backend.opengl.GlDevice;
import com.mojang.renderpearl.backend.opengl.GlHeuristics;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.GlLean;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * On NVIDIA cards the game keeps no buffer mapped, so every small write (the place of a mob, the settings of a pass) maps
 * and unmaps a whole buffer, and with it the driver's own thread is waited for. Buffers that are only there to be written
 * by the processor, and that the game guards with fences itself, stay mapped here. All others stay as the game wants them.
 */
@Mixin(targets = "com.mojang.renderpearl.backend.opengl.BufferStorage$Mutable")
abstract class GlMappedMixin {
    @Unique private BufferStorage antimatter$lasting;

    @Inject(method = "createBuffer(Lcom/mojang/renderpearl/backend/opengl/GlDevice;Lcom/mojang/renderpearl/backend/opengl/GlHeuristics;Lcom/mojang/renderpearl/backend/opengl/DirectStateAccess;IJ)Lcom/mojang/renderpearl/backend/opengl/GlBuffer;", at = @At("HEAD"), cancellable = true)
    private void antimatter$stay(GlDevice device, GlHeuristics card, DirectStateAccess dsa, int usage, long size, CallbackInfoReturnable<GlBuffer> ci) {
        if ((usage & GpuBuffer.USAGE_MAP_WRITE) == 0 || (usage & GpuBuffer.USAGE_MAP_READ) != 0 || !Feature.GL_LEAN.on() || !card.isNvidia() || !GlLean.lasting()) return;
        if (antimatter$lasting == null) antimatter$lasting = GlLean.immutable();
        ci.setReturnValue(antimatter$lasting.createBuffer(device, card, dsa, usage, size));
    }
}
