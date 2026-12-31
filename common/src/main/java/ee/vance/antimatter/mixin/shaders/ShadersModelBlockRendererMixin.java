package ee.vance.antimatter.mixin.shaders;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.mesher.ExtRecorder;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.world.level.BlockAndTintGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Vanilla's quad path inside a section compile (blocks the fast mesher leaves to vanilla, vanilla's own compile):
 * vanilla writes its vertices unchanged; a selected shader pack's extended vertex also gets each vertex's colour
 * without face shade and smooth lighting, and the smooth lighting alone ({@link ExtRecorder#quad}).
 */
@Mixin(ModelBlockRenderer.class)
abstract class ShadersModelBlockRendererMixin {
    @WrapOperation(method = "putQuadData", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;putBulkData(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lnet/minecraft/client/renderer/block/model/BakedQuad;[FFFFF[IIZ)V"))
    private void antimatter$extColor(VertexConsumer consumer, PoseStack.Pose pose, BakedQuad quad, float[] brightness, float red, float green,
                                     float blue, float alpha, int[] light, int overlay, boolean readAlpha, Operation<Void> original,
                                     @Local(argsOnly = true) BlockAndTintGetter level) {
        original.call(consumer, pose, quad, brightness, red, green, blue, alpha, light, overlay, readAlpha);
        ExtRecorder r = ExtRecorder.current();
        if (r != null && consumer instanceof BufferBuilder bb && quad.getVertices().length == 32 && brightness.length == 4) {
            float shade = level.getShade(quad.getDirection(), quad.isShade());
            r.quad(bb, quad.getVertices(), red, green, blue, brightness[0], brightness[1], brightness[2], brightness[3], shade);
        }
    }
}
