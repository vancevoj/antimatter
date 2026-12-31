package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.WaterSheets;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.TerrainRenderPipelineVariant;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The blended layer's programs learn to repeat a texture over a joined face (WaterSheets). */
@Mixin(RenderPipelines.class)
abstract class SheetPipelineMixin {
    @ModifyExpressionValue(method = "lambda$terrain$0", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/pipeline/RenderPipeline$Builder;withFragmentShader(Ljava/lang/String;)Lcom/mojang/blaze3d/pipeline/RenderPipeline$Builder;"))
    private static RenderPipeline.Builder antimatter$sheets(RenderPipeline.Builder made, @Local(argsOnly = true, ordinal = 1) RenderPipelines.TerrainParameters land) {
        if (land.variant() != TerrainRenderPipelineVariant.TRANSLUCENT || !Feature.WATER_SHEETS.on()) return made;
        WaterSheets.asked = true;
        return made.withShaderDefine("ANTIMATTER_SHEETS");
    }
}
