package ee.vance.antimatter.mixin.distantland;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.land.LandDown;
import net.minecraft.client.renderer.ViewArea;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The game sorts the sections in view into a box, and the box is only as tall as the render distance is wide. What lies below it falls into
 * the same place as something else, and one of the two is gone. With chunks drawn far below the eye (LandDownMixin) it has to hold the world.
 */
@Mixin(targets = "net.minecraft.client.renderer.SectionOcclusionGraph$GraphStorage")
abstract class LandBoxMixin {
    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ViewArea;getViewDistance()I"))
    private int antimatter$tall(int sections, @Local(argsOnly = true) ViewArea area) {
        return Feature.DISTANT_LAND.on() ? LandDown.box(sections, area.sectionCount()) : sections;
    }
}
