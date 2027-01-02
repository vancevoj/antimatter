package rip.antimatter.mixin.terrain;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import rip.antimatter.modern.SkyLast;
import net.minecraft.client.renderer.RenderPipelines;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderPipelines.class)
abstract class SkyPipelineMixin {
    @Shadow private static RenderPipeline register(RenderPipeline pipeline) {
        throw new AssertionError();
    }

    @Inject(method = "<clinit>", at = @At("RETURN"))
    private static void antimatter$sky(CallbackInfo ci) {
        SkyLast.register(p -> register(p));
    }
}
