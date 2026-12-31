package ee.vance.antimatter.mixin.renderscale;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.pipeline.RenderTarget;
import ee.vance.antimatter.scale.RenderScale;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** render.scale: the getter answers the scaled world target while the level renders; the field itself never changes. */
@Mixin(Minecraft.class)
abstract class MinecraftRenderScaleMixin {
    @ModifyReturnValue(method = "getMainRenderTarget", at = @At("RETURN"))
    private RenderTarget antimatter$scaledWorld(RenderTarget main) {
        return RenderScale.swapped ? RenderScale.target(main) : main;
    }

    /** A level render that threw while swapped: give the getter back before anything else runs. */
    @Inject(method = "runTick", at = @At("HEAD"))
    private void antimatter$scaleAbort(boolean renderLevel, CallbackInfo ci) {
        RenderScale.abort();
    }
}
