package ee.vance.antimatter.mixin.sectionpick;

import ee.vance.antimatter.frame.SectionPick;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SectionRenderDispatcher.RenderSection.class)
abstract class RenderSectionPickMixin {
    @Inject(method = "setOrigin", at = @At("RETURN"))
    private void antimatter$moved(int x, int y, int z, CallbackInfo ci) {
        SectionPick.moved();
    }
}
