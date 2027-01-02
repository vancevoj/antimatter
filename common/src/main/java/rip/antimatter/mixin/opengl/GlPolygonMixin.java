package rip.antimatter.mixin.opengl;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.backend.opengl.GlRenderPipeline;
import rip.antimatter.core.Feature;
import rip.antimatter.modern.GlLean;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Filled or as lines, and the program: said once, not again for every pass. */
@Mixin(GlRenderPipeline.class)
abstract class GlPolygonMixin {
    @WrapOperation(method = "bind", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;_polygonMode(II)V", remap = false))
    private void antimatter$once(int face, int mode, Operation<Void> original) {
        boolean same = GlLean.polygons(mode); // asked with the switch off too, so that it knows the truth when it comes on
        if (!same || !Feature.GL_LEAN.on()) original.call(face, mode);
    }

    @WrapOperation(method = "bind", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;_glUseProgram(I)V", remap = false))
    private void antimatter$program(int id, Operation<Void> original) {
        boolean same = GlLean.program(id);
        if (!same || !Feature.GL_LEAN.on()) original.call(id);
    }
}
