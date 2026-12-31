package ee.vance.antimatter.mixin.distantland;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.land.Land;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game lets new chunks come out of the fog's colour. Where the land was to be seen already that is a white patch, so there they are in their own colours at once. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
abstract class LandFadeMixin {
    @Shadow private long uploadedTime;

    @Inject(method = "updateUploadTime", at = @At("HEAD"))
    private void antimatter$overLand(CallbackInfo ci) {
        if (uploadedTime == 0 && Feature.DISTANT_LAND.on() && Land.showing()) uploadedTime = 1;
    }
}
