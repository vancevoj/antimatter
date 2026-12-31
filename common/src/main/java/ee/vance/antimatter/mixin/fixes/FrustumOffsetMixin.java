package ee.vance.antimatter.mixin.fixes;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla moves the culling camera back four blocks at a time until the camera's chunk cube fits in the frustum. In a
 * window about 100 times wider than tall (or the reverse), for example 2x900 pixels, the frustum is so thin that the
 * cube never fits in float precision and the loop never ends: the game freezes for good. The walk stops after
 * {@link #MAX_STEPS} steps (4096 blocks; an aspect ratio of 1:40 needs about 110), so such a window keeps drawing.
 */
@Mixin(Frustum.class)
abstract class FrustumOffsetMixin {
    @Unique
    private static final int MAX_STEPS = 1024;
    @Unique
    private int antimatter$offsetSteps;

    @Inject(method = "offsetToFullyIncludeCameraCube", at = @At("HEAD"))
    private void antimatter$startOffset(int offset, CallbackInfoReturnable<Frustum> cir) {
        antimatter$offsetSteps = 0;
    }

    @ModifyExpressionValue(method = "offsetToFullyIncludeCameraCube", require = 0,
            at = @At(value = "INVOKE", target = "Lorg/joml/FrustumIntersection;intersectAab(FFFFFF)I", remap = false))
    private int antimatter$boundOffset(int result) {
        return ++antimatter$offsetSteps > MAX_STEPS ? org.joml.FrustumIntersection.INSIDE : result;
    }
}
