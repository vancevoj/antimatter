package ee.vance.antimatter.mixin.sectionbuffers;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.join.SectionBuffers;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ViewArea.class)
abstract class ViewBuffersMixin {
    @Shadow public SectionRenderDispatcher.RenderSection[] sections;
    @Unique private SectionBuffers antimatter$views;

    @WrapMethod(method = "createSections")
    private void antimatter$create(SectionRenderDispatcher dispatcher, Operation<Void> original) {
        SectionBuffers view = SectionBuffers.begin();
        if (view == null) {
            original.call(dispatcher);
            return;
        }
        try {
            original.call(dispatcher);
        } finally {
            view.end();
        }
        view.verify(sections);
        antimatter$views = view;
    }

    @Inject(method = "releaseAllBuffers", at = @At("RETURN"))
    private void antimatter$released(CallbackInfo ci) {
        if (antimatter$views != null) {
            antimatter$views.released();
            antimatter$views = null;
        }
    }
}
