package ee.vance.antimatter.mixin.cull;

import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.modern.Unseen;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** After the game's own questions: one block entity outside the picture or behind a wall. */
@Mixin(BlockEntityRenderDispatcher.class)
abstract class BlockUnseenMixin {
    @Inject(method = "tryExtractRenderState", cancellable = true, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderer;createRenderState()Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;"))
    private void antimatter$unseen(BlockEntity e, float partial, ModelFeatureRenderer.CrumblingOverlay breaking, boolean global, CallbackInfoReturnable<BlockEntityRenderState> ci, @Local BlockEntityRenderer<?, ?> renderer) {
        if (!global && Unseen.hides(e, renderer)) ci.setReturnValue(null);
    }
}
