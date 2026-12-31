package ee.vance.antimatter.mixin.joinmesh;

import ee.vance.antimatter.join.JoinFirstView;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Terrain of the first view: as if it had been there for a long time. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
abstract class SectionFadeMixin {
    @Shadow private long uploadedTime;

    @Inject(method = "updateUploadTime", at = @At("HEAD"))
    private void antimatter$first(CallbackInfo ci) {
        if (uploadedTime == 0 && JoinFirstView.now()) uploadedTime = 1;
    }
}
