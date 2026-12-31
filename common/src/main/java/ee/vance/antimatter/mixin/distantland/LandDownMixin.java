package ee.vance.antimatter.mixin.distantland;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.land.LandDown;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** From high up the chunks below stay in view (LandDown). */
@Mixin(LevelRenderer.class)
abstract class LandDownMixin {
    @ModifyExpressionValue(method = "getRelativeFrom", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/LevelRenderer;lastViewDistance:I", ordinal = 1))
    private int antimatter$down(int sections) {
        return Feature.DISTANT_LAND.on() ? LandDown.sections(sections) : sections;
    }
}
