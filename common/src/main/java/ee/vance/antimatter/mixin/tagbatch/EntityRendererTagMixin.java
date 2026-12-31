package ee.vance.antimatter.mixin.tagbatch;

import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.fx.TagBatch;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla's name tag body: its screen rectangle decides whether it joins the open run (see {@link TagBatch}). */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererTagMixin<T extends Entity> {
    @Shadow @Final protected EntityRenderDispatcher entityRenderDispatcher;

    @Shadow
    public abstract Font getFont();

    @Inject(method = "renderNameTag", at = @At("HEAD"))
    private void antimatter$tagBegin(T entity, Component name, PoseStack poseStack, MultiBufferSource buffer, int light, float partialTick, CallbackInfo ci) {
        TagBatch.notTag();
        if (!TagBatch.usable(buffer)) {
            return;
        }
        try {
            // the same values vanilla's body computes next
            double d0 = this.entityRenderDispatcher.distanceToSqr(entity);
            if (!net.neoforged.neoforge.client.ClientHooks.isNameplateInRenderDistance(entity, d0)) {
                return;
            }
            Vec3 v = entity.getAttachments().getNullable(EntityAttachment.NAME_TAG, 0, entity.getViewYRot(partialTick));
            if (v == null) {
                return;
            }
            int i = "deadmau5".equals(name.getString()) ? -10 : 0;
            Matrix4f m = new Matrix4f(poseStack.last().pose()).translate((float) v.x, (float) (v.y + 0.5), (float) v.z)
                    .rotate(this.entityRenderDispatcher.cameraOrientation()).scale(0.025F, -0.025F, 0.025F);
            float f1 = (float) (-this.getFont().width(name) / 2);
            // glyphs span f1 .. f1 + width, the background one unit more on each side, rows i - 1 .. i + 9; margin 4
            TagBatch.beginTag((MultiBufferSource.BufferSource) buffer, m, f1 - 4.0F, i - 5.0F, -f1 + 4.0F + 1.0F, i + 13.0F);
        } catch (Throwable t) {
            TagBatch.close();
            Guard.fail(Feature.TAG_BATCH, t);
        }
    }

    @Inject(method = "renderNameTag", at = @At("RETURN"))
    private void antimatter$tagEnd(T entity, Component name, PoseStack poseStack, MultiBufferSource buffer, int light, float partialTick, CallbackInfo ci) {
        TagBatch.endTag();
    }
}
