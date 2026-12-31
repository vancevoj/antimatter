package ee.vance.antimatter.mixin.animtex;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.animtex.AnimTex;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Item quads written into the frame's own buffers (GUI slots, hotbar, hand, dropped items, frames) are drawn in this
 * frame: a sprite read there is a use for this frame, not a reason to animate it forever. HEAD and RETURN brackets (a
 * method wrapper would move the other groups' hooks out of this method); a throw inside is cleared at the next pass.
 */
@Mixin(ItemRenderer.class)
public abstract class ItemRendererAnimMixin {
    @Inject(method = "renderQuadList", at = @At("HEAD"))
    private void antimatter$immediateBegin(PoseStack poseStack, VertexConsumer buffer, List<BakedQuad> quads, ItemStack stack, int light, int overlay,
                                           CallbackInfo ci) {
        AnimTex.beginImmediate(buffer);
    }

    @Inject(method = "renderQuadList", at = @At("RETURN"))
    private void antimatter$immediateEnd(PoseStack poseStack, VertexConsumer buffer, List<BakedQuad> quads, ItemStack stack, int light, int overlay,
                                         CallbackInfo ci) {
        AnimTex.endImmediate();
    }
}
