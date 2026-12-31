package ee.vance.antimatter.mixin.uploads;

import ee.vance.antimatter.chunks.UploadTag;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Remembers on the compile task whether the player caused it (the dirty flag is cleared right after scheduling). */
@Mixin(SectionRenderDispatcher.RenderSection.class)
abstract class RenderSectionMixin {
    @Inject(method = "createCompileTask", at = @At("RETURN"))
    private void antimatter$tag(CallbackInfoReturnable<Object> cir) {
        if (((SectionRenderDispatcher.RenderSection) (Object) this).isDirtyFromPlayer() && cir.getReturnValue() instanceof UploadTag tag) {
            tag.antimatter$markPlayer();
        }
    }
}
