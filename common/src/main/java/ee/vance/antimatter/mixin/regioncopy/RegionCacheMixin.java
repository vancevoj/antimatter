package ee.vance.antimatter.mixin.regioncopy;

import ee.vance.antimatter.modern.Regions;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** chunks.regionCopies: a new frame, block entities may have come or gone (see {@link Regions}). */
@Mixin(RenderRegionCache.class)
abstract class RegionCacheMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$frame(CallbackInfo ci) {
        if (Regions.on()) Regions.frame();
    }
}
