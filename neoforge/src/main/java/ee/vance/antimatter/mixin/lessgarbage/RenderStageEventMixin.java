package ee.vance.antimatter.mixin.lessgarbage;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.core.Feature;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * frame.lessGarbage: a render stage event posted without a pose stack (sky, each chunk layer, the level's end: about
 * seven a frame) makes its fresh empty one when a listener first asks for it, not when it is built. The listener gets
 * the same thing, a new identity pose stack of its own.
 */
@Mixin(RenderLevelStageEvent.class)
public abstract class RenderStageEventMixin {
    @Shadow
    @Final
    @Mutable
    private PoseStack poseStack;

    @WrapOperation(method = "<init>", at = @At(value = "NEW", target = "()Lcom/mojang/blaze3d/vertex/PoseStack;"))
    private PoseStack antimatter$noPoseYet(Operation<PoseStack> original) {
        return Feature.FRAME_GARBAGE.on() ? null : original.call();
    }

    @ModifyReturnValue(method = "getPoseStack", at = @At("RETURN"))
    private PoseStack antimatter$poseOnAsk(PoseStack pose) {
        if (pose == null) {
            pose = new PoseStack();
            this.poseStack = pose;
        }
        return pose;
    }
}
