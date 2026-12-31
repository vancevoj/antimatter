package ee.vance.antimatter.mixin.vulkan;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import com.mojang.renderpearl.frontend.FrontendRenderPipeline;
import ee.vance.antimatter.modern.Repeats;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;

/** The same pipeline again changes nothing, and a new one gets its values without writing them all down again (Repeats). */
@Mixin(FrontendRenderPass.class)
abstract class FrontPassMixin {
    @Shadow @Final private RenderPassBackend backend;
    @Shadow private FrontendRenderPipeline boundPipeline;
    @Shadow private boolean constantsPushed;

    @Inject(method = "setPipeline", at = @At("HEAD"), cancellable = true)
    private void antimatter$again(CompiledRenderPipeline pipeline, CallbackInfo ci) {
        if (pipeline != boundPipeline || pipeline == null || !Repeats.on()) return;
        constantsPushed = false;
        Repeats.pipelines++;
        ci.cancel();
    }

    @WrapOperation(method = "setPipeline", at = @At(value = "INVOKE", target = "Ljava/util/HashMap;forEach(Ljava/util/function/BiConsumer;)V"))
    private void antimatter$values(HashMap<String, Object> values, BiConsumer<String, Object> set, Operation<Void> all) {
        if (!Repeats.on()) {
            all.call(values, set);
            return;
        }
        var places = boundPipeline.uniformIndices();
        for (Map.Entry<String, Object> e : values.entrySet()) {
            int i = places.getOrDefault(e.getKey(), -1);
            if (i != -1) backend.setUniform(i, e.getValue());
        }
    }
}
