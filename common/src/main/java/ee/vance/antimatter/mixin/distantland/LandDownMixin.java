package ee.vance.antimatter.mixin.distantland;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.land.LandDown;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** From high up the chunks below stay in view (LandDown). */
@Mixin(SectionOcclusionGraph.class)
abstract class LandDownMixin {
    @ModifyExpressionValue(method = "getRelativeFrom", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ViewArea;getViewDistance()I"))
    private int antimatter$down(int sections) {
        return Feature.DISTANT_LAND.on() ? LandDown.sections(sections) : sections;
    }
}
