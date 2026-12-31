package ee.vance.antimatter.mixin.prewarm;

import ee.vance.antimatter.gui.Prewarm;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ui.prewarm, see {@link Prewarm}: the last moment behind the loading screen, however short it was, and whether a tick closes it or a frame (join.exit). */
@Mixin(LevelLoadingScreen.class)
abstract class LoadingScreenMixin {
    @Inject(method = "onClose", at = @At("HEAD"))
    private void antimatter$behind(CallbackInfo ci) {
        Prewarm.behindTheLoadingScreen();
    }
}
