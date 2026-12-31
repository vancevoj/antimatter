package ee.vance.antimatter.mixin.bootsplit;

import ee.vance.antimatter.boot.FirstLoad;
import net.minecraft.util.thread.BlockableEventLoop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While the game thread only waits (its world is being opened), it goes on with the second part of the first load. */
@Mixin(BlockableEventLoop.class)
abstract class WaitingMixin {
    @Inject(method = "waitForTasks", at = @At("HEAD"), cancellable = true)
    private void antimatter$step(CallbackInfo ci) {
        if (FirstLoad.oneStep(this)) ci.cancel();
    }
}
