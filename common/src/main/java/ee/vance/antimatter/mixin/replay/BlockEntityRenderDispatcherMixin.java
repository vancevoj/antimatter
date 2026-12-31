package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.replay.Replay;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The tap: the one call every world block entity goes through (vanilla's loop, Sodium's loop), after the dispatcher's
 * own visibility checks and after any HEAD culling other mods add.
 */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherMixin {
    @WrapOperation(require = 0, method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;tryRender(Lnet/minecraft/world/level/block/entity/BlockEntity;Ljava/lang/Runnable;)V"))
    private void antimatter$tap(BlockEntity be, Runnable task, Operation<Void> original,
                                @Local(argsOnly = true) float partialTick, @Local(argsOnly = true) PoseStack poseStack,
                                @Local(argsOnly = true) MultiBufferSource bufferSource, @Local BlockEntityRenderer<?> renderer) {
        if (Replay.passThrough()) {
            original.call(be, task); // replay idle (off, paused, Iris, failed): no lambda per block entity
            return;
        }
        Replay.dispatch(be, renderer, partialTick, poseStack, bufferSource, () -> original.call(be, task));
    }

    /**
     * Cached early-out before the dispatcher's own work (renderer lookup, validity, lambda): for a cached block entity
     * whose state, light, ticker and re-check schedule say nothing can have changed, this marks it for its section
     * draw and returns. Sodium calls this method per block entity, so this is the Sodium fast path. Also the timing
     * bracket for the bench (whole dispatcher call, both modes).
     */
    @Inject(require = 0, method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At("HEAD"), cancellable = true)
    private void antimatter$optHead(BlockEntity be, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, CallbackInfo ci) {
        Replay.enterDispatch();
        if (Replay.fastHead(be, poseStack, bufferSource)) {
            Replay.exitDispatch();
            ci.cancel();
        }
    }

    @Inject(require = 0, method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At("RETURN"))
    private void antimatter$optReturn(BlockEntity be, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, CallbackInfo ci) {
        Replay.exitDispatch();
    }

    @Inject(require = 0, method = "onResourceManagerReload", at = @At("TAIL"))
    private void antimatter$reload(CallbackInfo ci) {
        Replay.clearAll();
    }
}
