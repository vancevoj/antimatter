package ee.vance.antimatter.mixin.emptybatch;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.BufferBuilder;
import ee.vance.antimatter.batch.EmptyBatch;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;

/** Keep the full flush, last shared batch, fixed buffer iterator and direct calls to endBatch(type) intact. */
@Mixin(MultiBufferSource.BufferSource.class)
public abstract class EmptyBatchMixin {
    @Shadow @Final protected Map<RenderType, BufferBuilder> startedBuilders;

    @WrapWithCondition(method = "endBatch()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;endBatch(Lnet/minecraft/client/renderer/RenderType;)V"))
    private boolean antimatter$flushFixed(MultiBufferSource.BufferSource source, RenderType type) {
        return !EmptyBatch.skip(source, type, startedBuilders);
    }
}
