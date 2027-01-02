package rip.antimatter.mixin.joinexit;

import rip.antimatter.core.Feature;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.multiplayer.LevelLoadTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The client can see its own section between two ticks. */
@Mixin(LevelLoadingScreen.class)
abstract class LevelLoadingExitMixin {
    @Shadow private LevelLoadTracker loadTracker;

    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void antimatter$ready(CallbackInfo ci) {
        if (!Feature.JOIN_EXIT.on()) return;
        loadTracker.tickClientLoad();
        if (loadTracker.isLevelReady()) {
            ((LevelLoadingScreen) (Object) this).onClose();
            ci.cancel();
        }
    }
}
