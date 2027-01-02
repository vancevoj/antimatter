package rip.antimatter.mixin.cull;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import rip.antimatter.modern.Unseen;

@Mixin(BlockEntityRenderDispatcher.class)
abstract class BlockUnseenMixin {
    /** What is drawn wherever it is (beacons and the like) has a renderer that is never asked about. */
    @Inject(method = "tryExtractRenderState", cancellable = true, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderer;createRenderState()Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;"))
    private void antimatter$unseen(BlockEntity e, float partial, ModelFeatureRenderer.CrumblingOverlay breaking, CallbackInfoReturnable<BlockEntityRenderState> ci, @Local BlockEntityRenderer<?, ?> renderer) {
        if (Unseen.hides(e, renderer)) ci.setReturnValue(null);
    }
}
