package ee.vance.antimatter.mixin.quad;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.quad.QuadFast;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Block model quads: the vanilla terrain mesher (worker threads) and block models drawn by entities and block entities. */
@Mixin(ModelBlockRenderer.class)
public abstract class ModelBlockRendererQuadMixin {
    @WrapOperation(method = "putQuadData", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;putBulkData(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lnet/minecraft/client/renderer/block/model/BakedQuad;[FFFFF[IIZ)V"))
    private void antimatter$fastTerrainQuad(VertexConsumer vc, PoseStack.Pose pose, BakedQuad quad, float[] brightness, float r, float g, float b, float a,
                                            int[] lightmap, int overlay, boolean readAlpha, Operation<Void> original) {
        if (Feature.QUAD_FAST.on() && brightness.length >= 4 && lightmap.length >= 4 && quad.getVertices().length == 32 && QuadFast.usable(vc)) {
            QuadFast.put(vc, pose, quad, brightness, r, g, b, a, lightmap, 0, overlay, readAlpha);
        } else {
            original.call(vc, pose, quad, brightness, r, g, b, a, lightmap, overlay, readAlpha);
        }
    }

    @WrapOperation(method = "renderQuadList", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;putBulkData(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lnet/minecraft/client/renderer/block/model/BakedQuad;FFFFII)V"))
    private static void antimatter$fastModelQuad(VertexConsumer vc, PoseStack.Pose pose, BakedQuad quad, float r, float g, float b, float a, int light, int overlay,
                                                 Operation<Void> original) {
        if (Feature.QUAD_FAST.on() && quad.getVertices().length == 32 && QuadFast.usable(vc)) {
            QuadFast.put(vc, pose, quad, null, r, g, b, a, null, light, overlay, false);
        } else {
            original.call(vc, pose, quad, r, g, b, a, light, overlay);
        }
    }
}
