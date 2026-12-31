package ee.vance.antimatter.mixin.wholeview;

import ee.vance.antimatter.frame.WholeView;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicReference;

/** terrain.wholeView: only sections that were never built count, a changed block does not. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
abstract class RenderSectionWholeMixin {
    @Shadow
    @Final
    public AtomicReference<SectionRenderDispatcher.CompiledSection> compiled;

    @Inject(method = "setCompiled", at = @At("HEAD"))
    private void antimatter$first(SectionRenderDispatcher.CompiledSection section, CallbackInfo ci) {
        if (compiled.get() == SectionRenderDispatcher.CompiledSection.UNCOMPILED) WholeView.built();
    }
}
