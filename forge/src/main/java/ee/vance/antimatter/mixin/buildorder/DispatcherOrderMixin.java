package ee.vance.antimatter.mixin.buildorder;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.chunks.BuildOrder;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.PriorityBlockingQueue;

/** Both compile queues become {@link BuildOrder}'s (same interface; vanilla's order while the feature is off). */
@Mixin(SectionRenderDispatcher.class)
abstract class DispatcherOrderMixin {
    @WrapOperation(method = "<init>(Lnet/minecraft/client/multiplayer/ClientLevel;Lnet/minecraft/client/renderer/LevelRenderer;Ljava/util/concurrent/Executor;ZLnet/minecraft/client/renderer/SectionBufferBuilderPack;I)V", at = @At(value = "INVOKE", target = "Lcom/google/common/collect/Queues;newPriorityBlockingQueue()Ljava/util/concurrent/PriorityBlockingQueue;", remap = false))
    private PriorityBlockingQueue<?> antimatter$high(Operation<PriorityBlockingQueue<?>> original) {
        return Feature.BUILD_ORDER.on() ? new BuildOrder.High() : original.call();
    }

    @WrapOperation(method = "<init>(Lnet/minecraft/client/multiplayer/ClientLevel;Lnet/minecraft/client/renderer/LevelRenderer;Ljava/util/concurrent/Executor;ZLnet/minecraft/client/renderer/SectionBufferBuilderPack;I)V", at = @At(value = "INVOKE", target = "Lcom/google/common/collect/Queues;newLinkedBlockingDeque()Ljava/util/concurrent/LinkedBlockingDeque;", remap = false))
    private LinkedBlockingDeque<?> antimatter$low(Operation<LinkedBlockingDeque<?>> original) {
        return Feature.BUILD_ORDER.on() ? new BuildOrder.Low() : original.call();
    }

    @Inject(method = "pollTask", at = @At("HEAD"))
    private void antimatter$pollStart(CallbackInfoReturnable<?> cir) {
        BuildOrder.pollStart();
    }

    @Inject(method = "pollTask", at = @At("RETURN"))
    private void antimatter$pollEnd(CallbackInfoReturnable<?> cir) {
        BuildOrder.pollEnd();
    }
}
