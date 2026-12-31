package ee.vance.antimatter.mixin.layerbits;

import ee.vance.antimatter.chunks.EmptyLayers;
import ee.vance.antimatter.chunks.LayerSet;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

/** A compiled section's layer set answers isEmpty from one bit per chunk layer (see {@link LayerSet}). */
@Mixin(SectionRenderDispatcher.CompiledSection.class)
public abstract class CompiledSectionLayerBitsMixin {
    @Shadow @Final @Mutable Set<RenderType> hasBlocks;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$layerBits(CallbackInfo ci) {
        if (!Feature.CHUNK_LAYER_BITS.on()) {
            return;
        }
        try {
            EmptyLayers.compiled(this);
            if (this.hasBlocks.getClass() == it.unimi.dsi.fastutil.objects.ObjectArraySet.class && this.hasBlocks.isEmpty()) {
                this.hasBlocks = new LayerSet(Math.max(1, RenderType.chunkBufferLayers().size()));
            } else {
                EmptyLayers.stop("untracked section layer set");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.CHUNK_LAYER_BITS, t);
        }
    }
}
