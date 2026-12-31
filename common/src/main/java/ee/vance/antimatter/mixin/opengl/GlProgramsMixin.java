package ee.vance.antimatter.mixin.opengl;

import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.SpvModule;
import com.mojang.renderpearl.backend.opengl.GlDebugLabel;
import com.mojang.renderpearl.backend.opengl.GlPipelineRecompiler;
import com.mojang.renderpearl.backend.opengl.GlProgram;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.GlPrograms;
import java.util.Map;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Shader programs are handed to the driver together (GlPrograms). */
@Mixin(GlPipelineRecompiler.class)
abstract class GlProgramsMixin {
    @Shadow @Final private GlStateManager stateManager;
    @Shadow @Final private GlDebugLabel debugLabels;

    @Inject(method = "decompileShaders", at = @At("RETURN"))
    private void antimatter$ready(CompiledRenderPipeline.CreateInfo info, CallbackInfoReturnable<Map<SpvModule, String>> ci) {
        if (ci.getReturnValue() != null && Feature.GL_LEAN.on()) GlPrograms.ready(info, ci.getReturnValue());
    }

    @Inject(method = "compileProgram", at = @At("HEAD"), cancellable = true)
    private void antimatter$take(CompiledRenderPipeline.CreateInfo info, Map<SpvModule, String> texts, CallbackInfoReturnable<GlProgram> ci) {
        GlProgram p = GlPrograms.take(texts, stateManager, debugLabels);
        if (p != null) ci.setReturnValue(p);
    }
}
