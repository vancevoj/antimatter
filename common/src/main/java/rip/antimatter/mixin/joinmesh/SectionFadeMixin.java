package rip.antimatter.mixin.joinmesh;

import rip.antimatter.join.JoinFirstView;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Terrain of the first view: as if it had been there for a long time. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
abstract class SectionFadeMixin {
    /** A time long ago: nothing to fade in. */
    @ModifyExpressionValue(method = "lambda$upload$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;getMillis()J"))
    private long antimatter$at(long now) {
        return JoinFirstView.now() ? 1 : now;
    }
}
