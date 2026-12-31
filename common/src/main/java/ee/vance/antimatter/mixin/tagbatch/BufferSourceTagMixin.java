package ee.vance.antimatter.mixin.tagbatch;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.fx.TagBatch;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Buffer requests and batch draws of vanilla's buffer source, as seen by an open name tag run. */
@Mixin(MultiBufferSource.BufferSource.class)
public abstract class BufferSourceTagMixin {
    @Shadow
    protected RenderType lastSharedType;

    @Inject(method = "getBuffer", at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
    private void antimatter$tagFresh(RenderType type, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<VertexConsumer> cir) {
        TagBatch.fresh = true;
    }

    @ModifyReturnValue(method = "getBuffer", at = @At("RETURN"))
    private VertexConsumer antimatter$tagRequest(VertexConsumer out, @Local(argsOnly = true) RenderType type) {
        if (Feature.TAG_BATCH.on()) {
            try {
                TagBatch.afterRequest((MultiBufferSource.BufferSource) (Object) this, type, out);
            } catch (Throwable t) {
                TagBatch.close();
                Guard.fail(Feature.TAG_BATCH, t);
            }
        } else {
            TagBatch.fresh = false;
        }
        return out;
    }

    @Inject(method = "endBatch(Lnet/minecraft/client/renderer/RenderType;Lcom/mojang/blaze3d/vertex/BufferBuilder;)V", at = @At("RETURN"))
    private void antimatter$tagDrawn(RenderType type, BufferBuilder builder, CallbackInfo ci) {
        TagBatch.afterDraw();
    }

    @Inject(method = "endBatch(Lnet/minecraft/client/renderer/RenderType;Lcom/mojang/blaze3d/vertex/BufferBuilder;)V", at = @At("HEAD"), cancellable = true)
    private void antimatter$tagDraw(RenderType type, BufferBuilder builder, CallbackInfo ci) {
        try {
            if (TagBatch.beforeDraw((MultiBufferSource.BufferSource) (Object) this, type, builder)) {
                // what vanilla's endBatch does after drawing
                if (type.equals(this.lastSharedType)) {
                    this.lastSharedType = null;
                }
                ci.cancel();
            }
        } catch (Throwable t) {
            TagBatch.close();
            Guard.fail(Feature.TAG_BATCH, t);
        }
    }
}
