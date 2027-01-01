package ee.vance.antimatter.mixin.unloadyield;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.join.UnloadPass;
import ee.vance.antimatter.join.UnloadProgress;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/**
 * During shutdown, the server gives each chunk tick unlimited time. A retry attached to a completed
 * future can immediately re-enter the same queue while a task to release a chunk waits on the server.
 * Let the outer shutdown loop poll its tasks and tick again. The queued retry still counts as work.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapUnloadMixin implements UnloadProgress {
    @Shadow @Final private ServerLevel level;
    @Unique private UnloadPass antimatter$pass;
    @Unique private boolean antimatter$yielded;

    @Override
    public boolean antimatter$takeYield() {
        boolean yielded = antimatter$yielded;
        antimatter$yielded = false;
        return yielded;
    }

    // Only around the tick call. The final explicit save and flush run outside this scope.
    @WrapOperation(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ChunkMap;processUnloads(Ljava/util/function/BooleanSupplier;)V"))
    private void antimatter$closing(ChunkMap map, BooleanSupplier time, Operation<Void> original) {
        UnloadPass previous = antimatter$pass;
        try {
            var server = level.getServer();
            if (server.isStopped() && server.isSameThread() && Feature.QUIT_UNLOAD.on()) {
                antimatter$pass = new UnloadPass();
            }
        } catch (Throwable failure) {
            Guard.fail(Feature.QUIT_UNLOAD, failure);
        }
        try {
            original.call(map, time);
        } finally {
            antimatter$pass = previous;
        }
    }

    @Inject(method = "scheduleUnload", at = @At("HEAD"))
    private void antimatter$scheduled(long pos, ChunkHolder holder, CallbackInfo ci) {
        if (antimatter$pass == null) return;
        try {
            // Here a changed save future reschedules the holder, even if the replacement already completed.
            antimatter$pass.scheduled(pos, holder.getChunkToSave().isDone());
        } catch (Throwable failure) {
            antimatter$pass = null;
            Guard.fail(Feature.QUIT_UNLOAD, failure);
        }
    }

    // The middle time check controls queue polling. Keep the drop scan, backlog floor and save scan intact.
    @ModifyExpressionValue(method = "processUnloads", at = @At(value = "INVOKE",
            target = "Ljava/util/function/BooleanSupplier;getAsBoolean()Z", ordinal = 1))
    private boolean antimatter$poll(boolean time) {
        if (antimatter$pass == null || !time) return time;
        if (antimatter$pass.canPoll(time)) return true;
        antimatter$yielded = true;
        return false;
    }
}
