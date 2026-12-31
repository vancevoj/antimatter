package ee.vance.antimatter.mixin.crowd;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.crowd.Crowd;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Applied before Replay's patch on this call, so inside it: what Replay holds ready never gets here. */
@Mixin(value = BlockEntityRenderDispatcher.class, priority = 900)
abstract class BlockDispatcherCrowdMixin {
    @WrapOperation(method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;tryRender(Lnet/minecraft/world/level/block/entity/BlockEntity;Ljava/lang/Runnable;)V"))
    private void antimatter$crowdBlock(BlockEntity be, Runnable task, Operation<Void> original, @Local(argsOnly = true) float partial,
                                       @Local(argsOnly = true) PoseStack poses, @Local(argsOnly = true) MultiBufferSource buffers) {
        if (!Crowd.takeBlock((BlockEntityRenderDispatcher) (Object) this, be, partial, poses, buffers)) original.call(be, task);
    }
}
