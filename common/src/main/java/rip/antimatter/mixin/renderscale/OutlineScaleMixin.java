package rip.antimatter.mixin.renderscale;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.PostChain;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** render.scale: the outlines of glowing things are worked on at the size of their own target, which is the window's. */
@Mixin(LevelRenderer.class)
abstract class OutlineScaleMixin {
    @Shadow @Final private RenderTarget entityOutlineTarget;

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/client/renderer/PostChain;addToFrame(Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;IILnet/minecraft/client/renderer/PostChain$TargetBundle;)V"))
    private void antimatter$size(PostChain chain, FrameGraphBuilder frame, int width, int height, PostChain.TargetBundle targets, Operation<Void> original) {
        original.call(chain, frame, entityOutlineTarget.width, entityOutlineTarget.height, targets);
    }
}
