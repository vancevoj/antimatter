package ee.vance.antimatter.mixin.batch;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.batch.Batcher;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.SequencedMap;

/**
 * B0 at the buffer source level only: the main source (RenderBuffers.bufferSource) keeps order-free runs in their own
 * buffers across type switches; every other point where vanilla draws first draws those runs.
 */
@Mixin(MultiBufferSource.BufferSource.class)
public abstract class BatchBufferSourceMixin implements ee.vance.antimatter.batch.BatchSource {
    @Shadow
    @Final
    protected SequencedMap<RenderType, ByteBufferBuilder> fixedBuffers;
    @Shadow
    @Final
    protected Map<RenderType, BufferBuilder> startedBuilders;
    @Shadow
    protected RenderType lastSharedType;

    @Shadow
    public abstract void endBatch(RenderType renderType);

    @Override
    public void antimatter$forget(RenderType type) {
        startedBuilders.remove(type);
    }

    @Override
    public void antimatter$put(RenderType type, BufferBuilder builder) {
        startedBuilders.put(type, builder);
    }

    @Override
    public void antimatter$endShared() {
        if (lastSharedType != null) {
            RenderType t = lastSharedType;
            endBatch(t);
            lastSharedType = null;
        }
    }

    @Inject(method = "getBuffer", at = @At("HEAD"), cancellable = true)
    private void antimatter$getBuffer(RenderType type, CallbackInfoReturnable<VertexConsumer> cir) {
        if (!Batcher.active() || !Batcher.isMain(this)) {
            return;
        }
        try {
            if (fixedBuffers.containsKey(type)) {
                return;
            }
            if (Batcher.orderFree(type)) {
                if (Batcher.isOpen(type)) {
                    cir.setReturnValue(Batcher.continueRun());
                    return;
                }
                if (startedBuilders.containsKey(type)) {
                    // vanilla's own builder from before batching switched on: vanilla handles it
                    return;
                }
                BufferBuilder b = Batcher.openRun(this, type);
                if (b != null) {
                    cir.setReturnValue(b);
                }
                return;
            }
            // a blended, sorted or custom type starts a new shared run: everything before it is drawn first
            if (!startedBuilders.containsKey(type)) {
                Batcher.closeAll(this);
            }
        } catch (Throwable t) {
            Batcher.fail(t);
        }
    }

    @Inject(method = "endBatch(Lnet/minecraft/client/renderer/RenderType;)V", at = @At("HEAD"))
    private void antimatter$endOne(RenderType type, CallbackInfo ci) {
        // Outline types draw into the entity outline target, never the main one: no order relation to our runs.
        if (type.isOutline() || !Batcher.hasPending() || Batcher.flushing()) {
            return;
        }
        try {
            if (Batcher.isMain(this)) {
                if (Batcher.isOpen(type)) {
                    Batcher.closeAll(this);
                } else {
                    // vanilla draws this type here and leaves its open run open: so do we
                    Batcher.drawClosed(this);
                }
            } else {
                Batcher.flushBeforeForeignDraw();
            }
        } catch (Throwable t) {
            Batcher.fail(t);
        }
    }

    @Inject(method = "endLastBatch", at = @At("HEAD"))
    private void antimatter$endLast(CallbackInfo ci) {
        endEverything();
    }

    @Inject(method = "endBatch()V", at = @At("HEAD"))
    private void antimatter$endAll(CallbackInfo ci) {
        endEverything();
    }

    /** Main: vanilla draws its open run here, so ours closes and everything is drawn. Other sources: a foreign draw. */
    private void endEverything() {
        if (!Batcher.hasPending() || Batcher.flushing()) {
            return;
        }
        try {
            if (Batcher.isMain(this)) {
                Batcher.closeAll(this);
            } else {
                Batcher.flushBeforeForeignDraw();
            }
        } catch (Throwable t) {
            Batcher.fail(t);
        }
    }
}
