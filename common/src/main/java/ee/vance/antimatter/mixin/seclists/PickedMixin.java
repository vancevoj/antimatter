package ee.vance.antimatter.mixin.seclists;

import ee.vance.antimatter.modern.SectionDraws;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Other sections came into view: the short lists are made anew. The terrain patches say it too, but those are not in when terrain.regions is off. */
@Mixin(LevelRenderer.class)
abstract class PickedMixin {
    @Inject(method = "clearVisibleSections", at = @At("RETURN"))
    private void antimatter$pickedLists(CallbackInfo ci) {
        SectionDraws.picked();
    }
}
