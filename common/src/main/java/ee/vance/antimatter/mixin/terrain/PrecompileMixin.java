package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.pipeline.PipelineCache;
import ee.vance.antimatter.modern.Direct;
import ee.vance.antimatter.modern.PlainDraws;
import java.util.stream.Stream;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Pipelines for land without indirect draws, or with lists of our own, are made while loading, like the game's own. */
@Mixin(RenderPipelines.class)
abstract class PrecompileMixin {
    @ModifyReturnValue(method = "dynamicPipelinesToPrecompile", at = @At("RETURN"))
    private static Stream<PipelineCache.Key> antimatter$plain(Stream<PipelineCache.Key> all) {
        return PlainDraws.prepare(Direct.prepare(all));
    }
}
