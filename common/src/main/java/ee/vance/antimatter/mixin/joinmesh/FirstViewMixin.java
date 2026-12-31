package ee.vance.antimatter.mixin.joinmesh;

import ee.vance.antimatter.join.JoinFirstView;
import net.minecraft.client.multiplayer.LevelLoadTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The game starts waiting for a new world here, and here it learns that the wait is over. */
@Mixin(LevelLoadTracker.class)
abstract class FirstViewMixin {
    @Inject(method = "startClientLoad", at = @At("HEAD"))
    private void antimatter$begin(CallbackInfo ci) {
        JoinFirstView.begin();
    }

    @Inject(method = "isLevelReady", at = @At("RETURN"))
    private void antimatter$ready(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) JoinFirstView.ready();
    }
}
