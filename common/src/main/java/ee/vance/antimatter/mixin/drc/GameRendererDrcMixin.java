package ee.vance.antimatter.mixin.drc;

import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.drc.Drc;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererDrcMixin {
    @org.spongepowered.asm.mixin.Shadow private boolean renderHand;

    /** The world is finished (AFTER_LEVEL dispatched), the hand comes next: split the frame into layers here. */
    @Inject(method = "renderLevel", at = @At(value = "INVOKE_STRING",
            target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=hand"))
    private void antimatter$drcSplit(float partialTick, long nanos, com.mojang.blaze3d.vertex.PoseStack viewPose, CallbackInfo ci, @Local(ordinal = 0) Matrix4f projection) {
        Drc.split(projection, this.renderHand);
    }

    /** Frame generation pause lab: the image the menu's blur reads. */
}
