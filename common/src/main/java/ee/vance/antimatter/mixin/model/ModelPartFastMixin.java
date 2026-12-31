package ee.vance.antimatter.mixin.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.model.FastModel;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The root of every model render: the whole part tree is walked by {@link FastModel} (same matrices, same order,
 * same vertices) or, when it declines or another mod hooks the walk, by vanilla; each part's cube compile then takes
 * the fast path (also when another mod calls compile itself).
 */
@Mixin(ModelPart.class)
public abstract class ModelPartFastMixin {
    @Inject(method = "compile", at = @At("HEAD"), cancellable = true)
    private void antimatter$fastCompile(PoseStack.Pose pose, VertexConsumer buffer, int packedLight, int packedOverlay, float r, float g, float b, float a, CallbackInfo ci) {
        if (Feature.MODEL_FAST.on() && FastModel.compile((ModelPart) (Object) this, pose, buffer, packedLight, packedOverlay, ee.vance.antimatter.plain.Old.argb(r, g, b, a))) {
            ci.cancel();
        }
    }

    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V", at = @At("HEAD"), cancellable = true)
    private void antimatter$fastRender(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, float r, float g, float b, float a, CallbackInfo ci) {
        if (Feature.MODEL_FAST.on() && FastModel.render((ModelPart) (Object) this, poseStack, buffer, packedLight, packedOverlay, ee.vance.antimatter.plain.Old.argb(r, g, b, a))) {
            ci.cancel();
        }
    }
}
