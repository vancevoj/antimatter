package ee.vance.antimatter.mixin.quad;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.animtex.AnimTex;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.quad.QuadFast;
import ee.vance.antimatter.quad.QuadList;
import net.minecraft.client.color.item.ItemColors;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Item quads (hand, item entities, frames, GUI when the icon atlas does not hold them). */
@Mixin(ItemRenderer.class)
public abstract class ItemRendererQuadMixin {
    @Shadow @Final private ItemColors itemColors;

    // Past the other patches at the head of the method, so what they opened can be closed again here.
    @Inject(method = "renderQuadList", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;last()Lcom/mojang/blaze3d/vertex/PoseStack$Pose;", ordinal = 0), cancellable = true)
    private void antimatter$wholeItem(PoseStack stack, VertexConsumer vc, List<BakedQuad> quads, ItemStack item, int light, int overlay, CallbackInfo ci) {
        if (Feature.ITEM_LISTS.on() && QuadList.draw(stack, vc, quads, item, light, overlay, itemColors)) {
            AnimTex.endImmediate();
            ci.cancel();
        }
    }

    @WrapOperation(method = "renderQuadList", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;putBulkData(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lnet/minecraft/client/renderer/block/model/BakedQuad;FFFFIIZ)V"))
    private void antimatter$fastQuad(VertexConsumer vc, PoseStack.Pose pose, BakedQuad quad, float r, float g, float b, float a, int light, int overlay,
                                     boolean readAlpha, Operation<Void> original) {
        if (Feature.QUAD_FAST.on() && quad.getVertices().length == 32 && QuadFast.usable(vc)) {
            QuadFast.put(vc, pose, quad, null, r, g, b, a, null, light, overlay, readAlpha);
        } else {
            original.call(vc, pose, quad, r, g, b, a, light, overlay, readAlpha);
        }
    }
}
