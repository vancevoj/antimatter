package ee.vance.antimatter.mixin.layerbits;

import ee.vance.antimatter.chunks.EmptyLayers;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A subclass could supply its own getCompiled, including side effects during an empty layer walk. */
@Mixin(RenderSection.class)
abstract class RenderSectionLayerBitsMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$checkSection(CallbackInfo ci) {
        if (((Object) this).getClass() != RenderSection.class) {
            EmptyLayers.stop("custom render section");
        }
    }
}
