package ee.vance.antimatter.mixin.seclists;

import ee.vance.antimatter.modern.SectionDraws;
import net.minecraft.client.SectionUpdateTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells when a section begins to wait for a new mesh, so that the walk over all sections in view can rest until then. */
@Mixin(SectionUpdateTracker.SectionDirtyState.class)
abstract class DirtyMarkMixin {
    @Shadow private boolean isDirty;
    @Shadow private long sectionNode;

    @Inject(method = "setDirty", at = @At("HEAD"))
    private void antimatter$mark(boolean fromPlayer, CallbackInfo ci) {
        if (!isDirty) SectionDraws.marks++;
    }

    @Inject(method = "setSectionNode", at = @At("HEAD"))
    private void antimatter$moved(long node, CallbackInfo ci) {
        if (node != sectionNode) SectionDraws.marks++;
    }
}
