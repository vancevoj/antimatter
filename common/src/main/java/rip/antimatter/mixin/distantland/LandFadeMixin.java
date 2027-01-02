package rip.antimatter.mixin.distantland;

import rip.antimatter.core.Feature;
import rip.antimatter.land.Land;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game lets new chunks come out of the fog's colour. Where the land was to be seen already that is a white patch, so there they are in their own colours at once. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
abstract class LandFadeMixin {
    /** A time long ago: nothing to fade in. */
    @ModifyExpressionValue(method = "lambda$upload$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;getMillis()J"))
    private long antimatter$at(long now) {
        return Feature.DISTANT_LAND.on() && Land.showing() ? 1 : now;
    }
}
